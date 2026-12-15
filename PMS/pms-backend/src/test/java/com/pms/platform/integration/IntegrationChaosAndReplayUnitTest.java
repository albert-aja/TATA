package com.pms.platform.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pms.platform.audit.AuditService;
import com.pms.platform.integration.IntegrationInboundService.AuthenticatedPartner;
import com.pms.platform.integration.ShipmentIntegrationPort.ReceiptSyncOutcome;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGrantView;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

class IntegrationChaosAndReplayUnitTest {

    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String SECRET = "pms-chaos-secret-v1";

    private static IntegrationProperties enabledProps() {
        return new IntegrationProperties(true, 5000L, 300L, 3000, 10000, Map.of("sms-key", SECRET));
    }

    private static IntegrationProperties disabledProps() {
        return new IntegrationProperties(false, 5000L, 300L, 3000, 10000, Map.of());
    }

    @Test
    void standaloneGuardHmacChaosAndUnsupportedVersionFailClosed() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ShipmentIntegrationPort shipPort = mock(ShipmentIntegrationPort.class);
        CostIntegrationPort costPort = mock(CostIntegrationPort.class);
        InboxService inbox = mock(InboxService.class);

        IntegrationInboundService disabled = new IntegrationInboundService(
                jdbc, disabledProps(), inbox, shipPort, costPort, CLOCK);
        assertThatThrownBy(() -> disabled.authenticate("SMS_CORE", "1", "v1=bad", new byte[0]))
                .isInstanceOf(NotFoundException.class);

        IntegrationInboundService inbound = new IntegrationInboundService(
                jdbc, enabledProps(), inbox, shipPort, costPort, CLOCK);
        UUID partnerId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from integ.integration_partner"), eq("SMS_CORE")))
                .thenReturn(List.of(Map.of("id", partnerId, "code", "SMS_CORE", "enabled", true, "secret_ref", "sms-key")));

        byte[] body = "{\"eventId\":\"abc\"}".getBytes(StandardCharsets.UTF_8);
        long epoch = NOW.getEpochSecond();
        String sig = HmacIntegrationAuth.sign(SECRET, epoch, body);

        AuthenticatedPartner auth = inbound.authenticate("SMS_CORE", Long.toString(epoch), sig, body);
        assertThat(auth.code()).isEqualTo("SMS_CORE");

        // Missing partner header
        assertThatThrownBy(() -> inbound.authenticate(" ", Long.toString(epoch), sig, body))
                .isInstanceOf(BadCredentialsException.class);
        // Stale timestamp (> 300s skew)
        long stale = epoch - 600L;
        assertThatThrownBy(() -> inbound.authenticate("SMS_CORE", Long.toString(stale),
                HmacIntegrationAuth.sign(SECRET, stale, body), body))
                .isInstanceOf(BadCredentialsException.class);
        // Tampered body
        assertThatThrownBy(() -> inbound.authenticate("SMS_CORE", Long.toString(epoch), sig,
                "{\"eventId\":\"tamper\"}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(BadCredentialsException.class);
        // Disabled partner
        when(jdbc.queryForList(contains("from integ.integration_partner"), eq("SMS_OFF")))
                .thenReturn(List.of(Map.of("id", partnerId, "code", "SMS_OFF", "enabled", false, "secret_ref", "sms-key")));
        assertThatThrownBy(() -> inbound.authenticate("SMS_OFF", Long.toString(epoch), sig, body))
                .isInstanceOf(BadCredentialsException.class);

        // Unsupported major version throws BusinessRuleException before touching inbox
        UUID v2Event = UUID.randomUUID();
        byte[] v2Body = ("{\"eventId\":\"" + v2Event + "\",\"eventType\":\"sms.goods.received\","
                + "\"eventVersion\":2,\"payload\":{}}").getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> inbound.receiveEvent(auth, v2Body))
                .isInstanceOf(BusinessRuleException.class);
        verify(inbox, never()).processOnce(any(), any(), any(), any());
    }

    @Test
    void duplicateReplayVarianceAndEntityMismatchReconcileCorrectly() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        InboxService inbox = new InboxService(jdbc);
        ShipmentIntegrationPort shipPort = mock(ShipmentIntegrationPort.class);
        CostIntegrationPort costPort = mock(CostIntegrationPort.class);

        IntegrationInboundService inbound = new IntegrationInboundService(
                jdbc, enabledProps(), inbox, shipPort, costPort, CLOCK);
        AuthenticatedPartner partner = new AuthenticatedPartner(UUID.randomUUID(), "SMS_CORE");

        UUID shipmentId = UUID.randomUUID();
        UUID lineId = UUID.randomUUID();
        UUID dupEventId = UUID.randomUUID();
        byte[] receiptBody = ("""
                {
                  "eventId": "%s",
                  "eventType": "sms.goods.received",
                  "eventVersion": 1,
                  "payload": {
                    "shipment_id": "%s",
                    "external_receipt_id": "%s",
                    "external_receipt_no": "RCV-01",
                    "receiver_legal_entity_ref": "TATA-RET",
                    "transfer_type": "INTERNAL_SAME_ENTITY",
                    "lines": [{"line_id": "%s", "qty_received": 5, "qty_rejected": 0}]
                  }
                }""".formatted(dupEventId, shipmentId, UUID.randomUUID(), lineId)).getBytes(StandardCharsets.UTF_8);

        // 1. Duplicate event -> inbox returns 0 -> DUPLICATE without invoking port
        when(jdbc.update(contains("insert into integ.inbox_event"), eq(dupEventId), eq(partner.id()), eq("sms.goods.received")))
                .thenReturn(0);
        when(jdbc.queryForList(contains("select status from integ.shipment_reconciliation"), eq(String.class), eq(shipmentId)))
                .thenReturn(List.of("MATCHED"));

        InboundEventAck dupAck = inbound.receiveEvent(partner, receiptBody);
        assertThat(dupAck.duplicate()).isTrue();
        assertThat(dupAck.status()).isEqualTo("DUPLICATE");
        assertThat(dupAck.reconciliationStatus()).isEqualTo("MATCHED");
        verify(shipPort, never()).applyPartnerReceipt(any(), any(), any());

        // 2. Entity mismatch sets recon status = ENTITY_MISMATCH
        UUID mismatchEventId = UUID.randomUUID();
        byte[] mismatchBody = new String(receiptBody, StandardCharsets.UTF_8)
                .replace(dupEventId.toString(), mismatchEventId.toString())
                .getBytes(StandardCharsets.UTF_8);
        when(jdbc.update(contains("insert into integ.inbox_event"), eq(mismatchEventId), eq(partner.id()), eq("sms.goods.received")))
                .thenReturn(1);
        when(shipPort.applyPartnerReceipt(eq(shipmentId), eq(mismatchEventId), any()))
                .thenReturn(new ReceiptSyncOutcome(shipmentId, "SHP/FAC1/2026/1", "DISPATCHED", true,
                        List.of(Map.of("reason", "ENTITY_MISMATCH"))));

        InboundEventAck mismatchAck = inbound.receiveEvent(partner, mismatchBody);
        assertThat(mismatchAck.duplicate()).isFalse();
        assertThat(mismatchAck.reconciliationStatus()).isEqualTo("ENTITY_MISMATCH");

        // 3. Rejection event marks VARIANCE_OPEN with qtyReceived forced to 0
        UUID rejEventId = UUID.randomUUID();
        byte[] rejBody = ("""
                {
                  "eventId": "%s",
                  "eventType": "sms.goods.rejected",
                  "eventVersion": 1,
                  "payload": {
                    "shipment_id": "%s",
                    "lines": [{"line_id": "%s", "qty_received": 5, "qty_rejected": 5}]
                  }
                }""".formatted(rejEventId, shipmentId, lineId)).getBytes(StandardCharsets.UTF_8);
        when(jdbc.update(contains("insert into integ.inbox_event"), eq(rejEventId), eq(partner.id()), eq("sms.goods.rejected")))
                .thenReturn(1);
        when(shipPort.applyPartnerReceipt(eq(shipmentId), eq(rejEventId), any()))
                .thenReturn(new ReceiptSyncOutcome(shipmentId, "SHP/FAC1/2026/1", "DISPATCHED", false, List.of()));

        InboundEventAck rejAck = inbound.receiveEvent(partner, rejBody);
        assertThat(rejAck.reconciliationStatus()).isEqualTo("VARIANCE_OPEN");
    }

    @SuppressWarnings("unchecked")
    @Test
    void outboxDispatcherBackoffDeadLetterAndReplayGuardWorkUnderChaos() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PlatformTransactionManager txm = mock(PlatformTransactionManager.class);
        when(txm.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        OutboxSender sender = mock(OutboxSender.class);

        UUID outboxId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID aggId = UUID.randomUUID();
        OutboxMessage msg = new OutboxMessage(eventId, "pms.shipment.dispatched", 1, "SHIPMENT", aggId, 1L, eventId, UUID.randomUUID(), "{}");

        // First failure (attempts=0 -> attempts=1, status=FAILED with 30s backoff)
        when(jdbc.query(contains("from integ.outbox_event e join integ.integration_partner"), any(RowMapper.class),
                any(OffsetDateTime.class), anyInt()))
                .thenReturn(List.of(newOutboxRowReflectionOrDirect(jdbc, msg, outboxId, 0, "SMS_CORE")));
        when(sender.send(any(OutboxMessage.class), eq("SMS_CORE"))).thenThrow(new RuntimeException("Connection timed out"));

        OutboxDispatcher dispatcher = new OutboxDispatcher(jdbc, txm, sender, CLOCK);
        int processed = dispatcher.dispatchOnce();
        assertThat(processed).isEqualTo(1);
        verify(jdbc).update(contains("set status = 'FAILED'"),
                eq(1), eq("Connection timed out"),
                eq(OffsetDateTime.ofInstant(NOW.plus(OutboxDispatcher.BACKOFF[0]), ZoneOffset.UTC)),
                eq(outboxId));

        // Fifth failure (attempts=4 -> attempts=5 >= MAX_ATTEMPTS -> status=DEAD)
        when(jdbc.query(contains("from integ.outbox_event e join integ.integration_partner"), any(RowMapper.class),
                any(OffsetDateTime.class), anyInt()))
                .thenAnswer(inv -> {
                    RowMapper<Object> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(outboxId);
                    when(rs.getObject("event_id", UUID.class)).thenReturn(eventId);
                    when(rs.getString("event_type")).thenReturn("pms.shipment.dispatched");
                    when(rs.getInt("event_version")).thenReturn(1);
                    when(rs.getString("aggregate_type")).thenReturn("SHIPMENT");
                    when(rs.getObject("aggregate_id", UUID.class)).thenReturn(aggId);
                    when(rs.getLong("aggregate_version")).thenReturn(1L);
                    when(rs.getObject("correlation_id", UUID.class)).thenReturn(eventId);
                    when(rs.getObject("partner_id", UUID.class)).thenReturn(UUID.randomUUID());
                    when(rs.getString("payload")).thenReturn("{}");
                    when(rs.getInt("attempts")).thenReturn(4);
                    when(rs.getString("partner_code")).thenReturn("SMS_CORE");
                    return List.of(rm.mapRow(rs, 0));
                });
        dispatcher.dispatchOnce();
        verify(jdbc).update(contains("set status = 'DEAD'"), eq(5), eq("Connection timed out"), eq(outboxId));

        // Admin replay guard: rejects SENT, resets DEAD -> PENDING attempts=0
        NamedParameterJdbcTemplate named = mock(NamedParameterJdbcTemplate.class);
        ScopeGuard scope = mock(ScopeGuard.class);
        ScopeCatalog emptyCatalog = new ScopeCatalog() {
            public Set<UUID> allFactories() { return Set.of(); }
            public Set<UUID> factoriesOfLegalEntity(UUID id) { return Set.of(); }
            public Optional<UUID> factoryOfWarehouse(UUID id) { return Optional.empty(); }
        };
        when(scope.current()).thenReturn(ScopeContext.of(
                List.of(new ScopeGrantView("INTEG_MANAGE", "ORG", null)), emptyCatalog));
        IntegrationAdminService admin = new IntegrationAdminService(jdbc, named, scope, enabledProps(), mock(AuditService.class));

        UUID sentId = UUID.randomUUID();
        when(jdbc.queryForObject(contains("for update"), eq(String.class), eq(sentId))).thenReturn("SENT");
        assertThatThrownBy(() -> admin.replayOutbox(sentId)).isInstanceOf(ConflictException.class);

        when(jdbc.queryForObject(contains("for update"), eq(String.class), eq(outboxId))).thenReturn("DEAD");
        when(named.query(any(String.class), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of(new OutboxEventSummary(
                        outboxId, eventId, "pms.shipment.dispatched", 1, "SHIPMENT", aggId, 1L,
                        UUID.randomUUID(), "SMS_CORE", "PENDING", 0, NOW, null, NOW, null)));
        OutboxEventSummary res = admin.replayOutbox(outboxId);
        assertThat(res.status()).isEqualTo("PENDING");
        assertThat(res.attempts()).isZero();
    }

    @SuppressWarnings("unchecked")
    private static Object newOutboxRowReflectionOrDirect(JdbcTemplate jdbc, OutboxMessage msg,
                                                        UUID outboxId, int attempts, String partnerCode) throws Exception {
        // Trigger RowMapper inside OutboxDispatcher via ResultSet mock cleanly without reflection
        var m = OutboxDispatcher.class.getDeclaredClasses()[0];
        var ctor = m.getDeclaredConstructor(UUID.class, OutboxMessage.class, int.class, String.class);
        ctor.setAccessible(true);
        return ctor.newInstance(outboxId, msg, attempts, partnerCode);
    }
}
