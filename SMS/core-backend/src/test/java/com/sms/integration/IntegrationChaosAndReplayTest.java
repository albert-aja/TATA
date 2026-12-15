package com.sms.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sms.common.web.BusinessRuleException;
import com.sms.common.web.ConflictException;
import com.sms.common.web.NotFoundException;
import com.sms.costing.CostSnapshotIngestionService;
import com.sms.costing.CostingDtos.CostDigestReconcileResult;
import com.sms.costing.MarginRecognitionHook;
import com.sms.integration.IntegrationDtos.HandshakeResponse;
import com.sms.integration.IntegrationDtos.InboundEventAck;
import com.sms.integration.IntegrationDtos.OutboxEventResponse;
import com.sms.integration.IntegrationOutboxSender.OutboxMessage;
import com.sms.integration.IntegrationOutboxSender.SendResult;
import com.sms.integration.IntegrationPartnerInboundService.AuthenticatedPartner;
import com.sms.inventory.StockUnitRepository;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class IntegrationChaosAndReplayTest {

    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SECRET = "sms-chaos-secret-v1";

    private static IntegrationProperties enabledProps() {
        IntegrationProperties props = new IntegrationProperties();
        props.setEnabled(true);
        props.setMaxSkewSeconds(300L);
        props.setPartnerSecrets(Map.of("pms-key", SECRET));
        return props;
    }

    @Test
    void standaloneDisabledGuardAndHmacChaosAreRejectedFailClosed() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IntegrationProperties disabled = new IntegrationProperties();
        disabled.setEnabled(false);

        IntegrationPartnerInboundService disabledInbound = new IntegrationPartnerInboundService(
                jdbc, disabled, JSON, mock(PmsLinkResolver.class), mock(StockUnitRepository.class), CLOCK);
        assertThrows(NotFoundException.class,
                () -> disabledInbound.authenticate("PMS_MAIN", "1", "v1=dead", new byte[0]));

        IntegrationPartnerInboundService inbound = new IntegrationPartnerInboundService(
                jdbc, enabledProps(), JSON, mock(PmsLinkResolver.class), mock(StockUnitRepository.class), CLOCK);

        UUID partnerId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from integration_partner"), eq("PMS_MAIN")))
                .thenReturn(List.of(Map.of("id", partnerId, "code", "PMS_MAIN", "enabled", true, "secret_ref", "pms-key")));

        byte[] body = "{\"eventId\":\"123\"}".getBytes(StandardCharsets.UTF_8);
        long validEpoch = NOW.getEpochSecond();
        String validSig = HmacIntegrationAuth.sign(SECRET, validEpoch, body);

        AuthenticatedPartner ok = inbound.authenticate("PMS_MAIN", Long.toString(validEpoch), validSig, body);
        assertEquals("PMS_MAIN", ok.code());

        // Expired timestamp (> 300s skew)
        long staleEpoch = validEpoch - 600L;
        String staleSig = HmacIntegrationAuth.sign(SECRET, staleEpoch, body);
        assertThrows(BadCredentialsException.class,
                () -> inbound.authenticate("PMS_MAIN", Long.toString(staleEpoch), staleSig, body));

        // Tampered body
        byte[] tampered = "{\"eventId\":\"999\"}".getBytes(StandardCharsets.UTF_8);
        assertThrows(BadCredentialsException.class,
                () -> inbound.authenticate("PMS_MAIN", Long.toString(validEpoch), validSig, tampered));

        // Disabled partner
        when(jdbc.queryForList(contains("from integration_partner"), eq("PMS_OFF")))
                .thenReturn(List.of(Map.of("id", partnerId, "code", "PMS_OFF", "enabled", false, "secret_ref", "pms-key")));
        assertThrows(BadCredentialsException.class,
                () -> inbound.authenticate("PMS_OFF", Long.toString(validEpoch), validSig, body));
    }

    @Test
    void handshakeDuplicateInboxAndUnsupportedVersionBehaveDeterministically() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IntegrationPartnerInboundService inbound = new IntegrationPartnerInboundService(
                jdbc, enabledProps(), JSON, mock(PmsLinkResolver.class), mock(StockUnitRepository.class), CLOCK);
        AuthenticatedPartner partner = new AuthenticatedPartner(UUID.randomUUID(), "PMS_MAIN");

        HandshakeResponse hs = inbound.handshake(partner);
        assertEquals("sms", hs.system());
        assertEquals(List.of("v1"), hs.supportedVersions());
        assertTrue(hs.acceptedEvents().contains("pms.cost.correction_published"));

        // Unsupported major version -> 400 BusinessRuleException before inbox insert
        UUID v2Event = UUID.randomUUID();
        byte[] v2Body = ("{\"eventId\":\"" + v2Event + "\",\"eventType\":\"pms.shipment.dispatched\","
                + "\"eventVersion\":2,\"payload\":{}}").getBytes(StandardCharsets.UTF_8);
        assertThrows(BusinessRuleException.class, () -> inbound.receiveEvent(partner, v2Body));
        verify(jdbc, never()).update(contains("into integration_inbox_event"), any(), any(), any());

        // Duplicate eventId replay -> DUPLICATE ack without inserting inbound_shipment
        UUID dupEvent = UUID.randomUUID();
        UUID extShip = UUID.randomUUID();
        UUID localShip = UUID.randomUUID();
        byte[] dupBody = ("{\"eventId\":\"" + dupEvent + "\",\"eventType\":\"pms.shipment.dispatched\","
                + "\"eventVersion\":1,\"payload\":{\"shipment_id\":\"" + extShip + "\"}}")
                .getBytes(StandardCharsets.UTF_8);
        when(jdbc.update(contains("into integration_inbox_event"), eq(dupEvent), eq(partner.id()), eq("pms.shipment.dispatched")))
                .thenReturn(0);
        when(jdbc.queryForList(contains("from inbound_shipment where external_shipment_id"), eq(extShip)))
                .thenReturn(List.of(Map.of("id", localShip, "status", "EXPECTED")));

        InboundEventAck ack = inbound.receiveEvent(partner, dupBody);
        assertTrue(ack.duplicate());
        assertEquals("DUPLICATE", ack.status());
        assertEquals(localShip, ack.inboundShipmentId());
        verify(jdbc, never()).update(contains("into inbound_shipment ("), any(Object[].class));
    }

    @SuppressWarnings("unchecked")
    @Test
    void costOutOfOrderArrivalResolvesGapDuplicateHashMismatchAndUnitCorrection() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ObjectProvider<MarginRecognitionHook> hookProvider = mock(ObjectProvider.class);
        MarginRecognitionHook hook = mock(MarginRecognitionHook.class);
        when(hookProvider.getIfAvailable()).thenReturn(hook);

        CostSnapshotIngestionService costSvc = new CostSnapshotIngestionService(
                jdbc, JSON, enabledProps(), hookProvider, CLOCK);

        UUID costRef = UUID.randomUUID();
        String hashV3 = "c".repeat(64);
        String hashV2 = "d".repeat(64);

        // 1. Version 3 arrives before v2 -> records VERSION_GAP for version 2
        when(jdbc.queryForList(contains("select id from mfg_cost_snapshot where event_id"), any(UUID.class)))
                .thenReturn(List.of());
        when(jdbc.queryForObject(contains("select count(*) from mfg_cost_snapshot where source_cost_ref"),
                eq(Integer.class), eq(costRef), eq(2))).thenReturn(0);
        when(jdbc.update(contains("insert into mfg_cost_snapshot ("), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(1);

        JsonNode corrV3 = JSON.readTree("""
                {
                  "cost_ref": "%s",
                  "target_type": "PRODUCTION_COST",
                  "scope": "UNIT",
                  "cost_version": 3,
                  "supersedes_version": 2,
                  "reason_code": "SCRAP_ADJ",
                  "corrected_at": "2026-12-15T09:00:00Z",
                  "legal_entity_ref": "TATA",
                  "factory_ref": "FAC1",
                  "pms_item_code": "FG-TV-55",
                  "lot_no": "LOT-1",
                  "base_uom": "PCS",
                  "currency": "IDR",
                  "cost_per_base_uom": 2100000,
                  "elements": [{"element": "MATERIAL", "amount_per_base_uom": 2100000}],
                  "units": [{"serial_no": "SN-900", "unit_cost": 2100000}],
                  "content_hash": "%s"
                }""".formatted(costRef, hashV3));

        UUID snap3 = costSvc.ingest(UUID.randomUUID(), "pms.cost.correction_published", corrV3);
        assertNotNull(snap3);
        verify(jdbc).update(contains("insert into mfg_cost_reconciliation_alert"),
                any(), eq((String) null), eq(costRef), eq(2), eq("FAC1"), eq("VERSION_GAP"), any());
        // Verify UNIT-scoped correction inserted serial SN-900
        verify(jdbc).update(contains("insert into mfg_cost_snapshot ("), any(), any(), eq(costRef), eq(3),
                eq("ACTUAL"), eq("CORRECTION"), eq("UNIT"), eq("TATA"), eq("FAC1"),
                eq("FG-TV-55"), any(), eq("LOT-1"), eq("SN-900"), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), eq(hashV3), any());

        // 2. Late v2 arrives -> auto-resolves open VERSION_GAP/COST_MISSING alerts for v2
        JsonNode finV2 = JSON.readTree("""
                {
                  "cost_ref": "%s",
                  "production_cost_id": "%s",
                  "cost_version": 2,
                  "scope": "LOT",
                  "legal_entity_ref": "TATA",
                  "factory_ref": "FAC1",
                  "pms_item_code": "FG-TV-55",
                  "lot_no": "LOT-1",
                  "qty_good": 5,
                  "base_uom": "PCS",
                  "currency": "IDR",
                  "cost_per_base_uom": 2000000,
                  "elements": [{"element": "MATERIAL", "amount_per_base_uom": 2000000}],
                  "content_hash": "%s",
                  "completeness": "COMPLETE"
                }""".formatted(costRef, UUID.randomUUID(), hashV2));
        when(jdbc.queryForObject(contains("select count(*) from mfg_cost_snapshot where source_cost_ref"),
                eq(Integer.class), eq(costRef), eq(1))).thenReturn(1);
        costSvc.ingest(UUID.randomUUID(), "pms.cost.production_finalized", finV2);
        verify(jdbc).update(contains("update mfg_cost_reconciliation_alert"), eq(costRef), eq(2));

        // 3. Duplicate natural key with fresh eventId and mismatched hash -> keeps existing ID, skips elements, alerts
        UUID existingId = UUID.randomUUID();
        when(jdbc.update(contains("insert into mfg_cost_snapshot ("), any(), any(), eq(costRef), eq(2),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(0);
        when(jdbc.queryForList(contains("select id, content_hash"), eq(costRef), eq(2), any()))
                .thenReturn(List.of(Map.of("id", existingId, "content_hash", hashV2)));
        JsonNode tamperedV2 = JSON.readTree(finV2.toString().replace(hashV2, "f".repeat(64)));
        UUID returned = costSvc.ingest(UUID.randomUUID(), "pms.cost.production_finalized", tamperedV2);
        assertEquals(existingId, returned);
        verify(jdbc).update(contains("insert into mfg_cost_reconciliation_alert"),
                any(), eq((String) null), eq(costRef), eq(2), eq("FAC1"), eq("COST_HASH_MISMATCH"), any());
    }

    @Test
    void digestReconciliationDetectsMissingBehindAndHashMismatchOverSignedHttp() throws Exception {
        UUID missingRef = UUID.randomUUID();
        UUID behindRef = UUID.randomUUID();
        UUID mismatchRef = UUID.randomUUID();

        String digestJson = JSON.writeValueAsString(List.of(
                Map.of("costRef", missingRef.toString(), "costVersion", 1, "costType", "STANDARD",
                        "factoryRef", "FAC1", "itemCode", "SKU-1", "contentHash", "1".repeat(64)),
                Map.of("costRef", behindRef.toString(), "costVersion", 3, "costType", "ACTUAL",
                        "factoryRef", "FAC1", "itemCode", "SKU-2", "contentHash", "2".repeat(64)),
                Map.of("costRef", mismatchRef.toString(), "costVersion", 1, "costType", "ACTUAL",
                        "factoryRef", "FAC1", "itemCode", "SKU-3", "contentHash", "3".repeat(64))));

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/integration/v1/costs/digest", exchange -> {
            String sig = exchange.getRequestHeaders().getFirst(HmacIntegrationAuth.HEADER_SIGNATURE);
            assertNotNull(sig);
            assertTrue(sig.startsWith("v1="));
            byte[] out = digestJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, out.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(out);
            }
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            JdbcTemplate jdbc = mock(JdbcTemplate.class);
            when(jdbc.queryForList(contains("from integration_partner"), eq("PMS_MAIN")))
                    .thenReturn(List.of(Map.of(
                            "code", "PMS_MAIN",
                            "base_url", "http://127.0.0.1:" + port,
                            "secret_ref", "pms-key",
                            "enabled", true)));
            when(jdbc.queryForList(contains("from mfg_cost_snapshot"), eq(missingRef))).thenReturn(List.of());
            when(jdbc.queryForList(contains("from mfg_cost_snapshot"), eq(behindRef)))
                    .thenReturn(List.of(Map.of("cost_version", 2, "content_hash", "2".repeat(64))));
            when(jdbc.queryForList(contains("from mfg_cost_snapshot"), eq(mismatchRef)))
                    .thenReturn(List.of(Map.of("cost_version", 1, "content_hash", "9".repeat(64))));
            when(jdbc.query(contains("from mfg_cost_reconciliation_alert"), any(RowMapper.class), any(), any()))
                    .thenReturn(List.of());

            @SuppressWarnings("unchecked")
            CostSnapshotIngestionService costSvc = new CostSnapshotIngestionService(
                    jdbc, JSON, enabledProps(), mock(ObjectProvider.class), CLOCK);
            CostDigestReconcileResult res = costSvc.reconcileWithPartnerDigest("PMS_MAIN", "FAC1", null);

            assertEquals(3, res.digestCount());
            assertEquals(3, res.alertsCreated());
            verify(jdbc).update(contains("insert into mfg_cost_reconciliation_alert"),
                    any(), eq("PMS_MAIN"), eq(missingRef), eq(1), eq("FAC1"), eq("COST_MISSING"), any());
            verify(jdbc).update(contains("insert into mfg_cost_reconciliation_alert"),
                    any(), eq("PMS_MAIN"), eq(behindRef), eq(3), eq("FAC1"), eq("COST_VERSION_BEHIND"), any());
            verify(jdbc).update(contains("insert into mfg_cost_reconciliation_alert"),
                    any(), eq("PMS_MAIN"), eq(mismatchRef), eq(1), eq("FAC1"), eq("COST_HASH_MISMATCH"), any());
        } finally {
            server.stop(0);
        }
    }

    @SuppressWarnings("unchecked")
    @Test
    void smsOutboxReplayGuardsStatusAndDispatcherMovesFailuresToDeadAfterMaxAttempts() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IntegrationOutboxService outboxSvc = new IntegrationOutboxService(jdbc, JSON);
        ReflectionTestUtils.setField(outboxSvc, "integrationProperties", enabledProps());

        UUID sentId = UUID.randomUUID();
        when(jdbc.queryForObject(contains("for update"), eq(String.class), eq(sentId))).thenReturn("SENT");
        assertThrows(ConflictException.class, () -> outboxSvc.replay(sentId));

        UUID deadId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID aggId = UUID.randomUUID();
        when(jdbc.queryForObject(contains("for update"), eq(String.class), eq(deadId))).thenReturn("DEAD");
        when(jdbc.queryForObject(contains("from integration_outbox_event"), any(RowMapper.class), eq(deadId)))
                .thenReturn(new OutboxEventResponse(
                        deadId, eventId, "PMS_MAIN", "sms.goods.received", 1,
                        "inbound_shipment", aggId, "PENDING", 0, NOW, null, null, NOW));

        OutboxEventResponse replayed = outboxSvc.replay(deadId);
        assertEquals("PENDING", replayed.status());
        assertEquals(0, replayed.attempts());
        verify(jdbc).update(contains("set status = 'PENDING'"), eq(deadId));

        // Health summary reflects DEAD/alert state
        when(jdbc.queryForObject(contains("from integration_outbox_event where status = ?"), eq(Long.class), eq("DEAD")))
                .thenReturn(1L);
        when(jdbc.queryForObject(contains("from mfg_cost_reconciliation_alert"), eq(Long.class)))
                .thenReturn(2L);
        assertEquals("DEGRADED", outboxSvc.getHealthSummary().overallStatus());

        // Dispatcher moves to DEAD at 8th attempt
        PlatformTransactionManager txm = mock(PlatformTransactionManager.class);
        when(txm.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        IntegrationOutboxSender sender = mock(IntegrationOutboxSender.class);
        ObjectProvider<IntegrationOutboxSender> senderProvider = mock(ObjectProvider.class);
        when(senderProvider.getIfAvailable()).thenReturn(sender);

        OutboxMessage msg = new OutboxMessage(deadId, eventId, "PMS_MAIN", "sms.goods.received", 1,
                "inbound_shipment", aggId, 1, eventId, "{}");
        when(jdbc.query(contains("for update skip locked"), any(RowMapper.class))).thenReturn(List.of(msg));
        when(sender.send(msg)).thenReturn(new SendResult(false, 503, "Partner down", 25));
        when(jdbc.queryForObject(contains("select attempts from integration_outbox_event"), eq(Integer.class), eq(deadId)))
                .thenReturn(7);

        IntegrationOutboxDispatcher dispatcher = new IntegrationOutboxDispatcher(jdbc, new TransactionTemplate(txm), senderProvider);
        dispatcher.dispatchDue();

        verify(jdbc, times(1)).update(contains("insert into integration_delivery_log"),
                eq(deadId), eq("PMS_MAIN"), eq(503), eq(25L), eq("Partner down"));
        verify(jdbc).update(contains("set status = ?"),
                eq("DEAD"), eq(8), any(Timestamp.class), eq("Partner down"), eq(deadId));
        assertFalse(replayed.status().equals("DEAD"));
    }
}
