package com.sms.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sms.common.web.BusinessRuleException;
import com.sms.common.web.NotFoundException;
import com.sms.foundation.store.Store;
import com.sms.foundation.store.StoreRepository;
import com.sms.integration.IntegrationDtos.InboundEventAck;
import com.sms.integration.IntegrationDtos.InboundShipmentLineDetail;
import com.sms.integration.IntegrationDtos.ReceiveInboundLineCommand;
import com.sms.integration.IntegrationDtos.ReceiveInboundShipmentRequest;
import com.sms.integration.IntegrationPartnerInboundService.AuthenticatedPartner;
import com.sms.integration.PmsLinkResolver.ResolvedProductLink;
import com.sms.inventory.MovementType;
import com.sms.inventory.StockMovement;
import com.sms.inventory.StockMovementRepository;
import com.sms.inventory.StockUnit;
import com.sms.inventory.StockUnitRepository;
import com.sms.product.dto.ProductVariant;
import com.sms.product.repository.ProductVariantRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class InboundShipmentReceiptServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void disabledIntegrationThrows404SoSmsStaysStandalone() {
        IntegrationProperties props = new IntegrationProperties();
        props.setEnabled(false);

        IntegrationPartnerInboundService inbound = new IntegrationPartnerInboundService(
                mock(JdbcTemplate.class), props, JSON, mock(PmsLinkResolver.class),
                mock(StockUnitRepository.class), CLOCK);

        assertThrows(NotFoundException.class,
                () -> inbound.authenticate("PMS_MAIN", "1", "v1=abc", new byte[0]));
    }

    @Test
    void duplicateInboxEventReturnsDuplicateWithoutReprocessing() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IntegrationProperties props = new IntegrationProperties();
        props.setEnabled(true);
        IntegrationPartnerInboundService inbound = new IntegrationPartnerInboundService(
                jdbc, props, JSON, mock(PmsLinkResolver.class), mock(StockUnitRepository.class), CLOCK);

        UUID eventId = UUID.randomUUID();
        UUID shipmentId = UUID.randomUUID();
        UUID localId = UUID.randomUUID();
        byte[] body = JSON.writeValueAsBytes(Map.of(
                "eventId", eventId,
                "eventType", "pms.shipment.dispatched",
                "eventVersion", 1,
                "payload", Map.of("shipment_id", shipmentId)));

        when(jdbc.update(org.mockito.ArgumentMatchers.contains("insert into integration_inbox_event"),
                eq(eventId), any(), eq("pms.shipment.dispatched"))).thenReturn(0);
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("from inbound_shipment where external_shipment_id"),
                eq(shipmentId))).thenReturn(List.of(Map.of("id", localId, "status", "EXPECTED")));

        InboundEventAck ack = inbound.receiveEvent(new AuthenticatedPartner(UUID.randomUUID(), "PMS_MAIN"), body);
        assertTrue(ack.duplicate());
        assertEquals("DUPLICATE", ack.status());
        assertEquals(localId, ack.inboundShipmentId());
    }

    @Test
    void dispatchIngestionFlagsUnmappedLocationAndMissingProduct() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PmsLinkResolver resolver = mock(PmsLinkResolver.class);
        IntegrationProperties props = new IntegrationProperties();
        props.setEnabled(true);

        IntegrationPartnerInboundService inbound = new IntegrationPartnerInboundService(
                jdbc, props, JSON, resolver, mock(StockUnitRepository.class), CLOCK);

        UUID eventId = UUID.randomUUID();
        UUID shipmentId = UUID.randomUUID();
        UUID lineId = UUID.randomUUID();
        byte[] body = JSON.writeValueAsBytes(Map.of(
                "eventId", eventId,
                "eventType", "pms.shipment.dispatched",
                "eventVersion", 1,
                "payload", Map.of(
                        "shipment_id", shipmentId,
                        "shipment_no", "SHP/F1/2026/001",
                        "transfer_type", "INTERNAL_SAME_ENTITY",
                        "from_legal_entity_ref", "LE-01",
                        "factory_ref", "FAC-1",
                        "ship_to_code", "UNMAPPED_STORE",
                        "ship_to_name", "Unknown Store",
                        "dispatched_at", NOW.toString(),
                        "pallets", List.of(),
                        "lines", List.of(Map.of(
                                "line_id", lineId,
                                "line_no", 1,
                                "pms_item_code", "FG-MISSING",
                                "base_uom", "EA",
                                "qty_base", 5,
                                "serials", List.of())))));

        when(jdbc.update(org.mockito.ArgumentMatchers.contains("insert into integration_inbox_event"),
                eq(eventId), any(), eq("pms.shipment.dispatched"))).thenReturn(1);
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("from inbound_shipment where external_shipment_id"),
                eq(shipmentId))).thenReturn(List.of());
        when(resolver.resolveStoreId("UNMAPPED_STORE", "FAC-1")).thenReturn(Optional.empty());
        when(resolver.resolveProductLink(eq("FG-MISSING"), any(), eq("FAC-1"), any(), any()))
                .thenReturn(Optional.empty());

        InboundEventAck ack = inbound.receiveEvent(new AuthenticatedPartner(UUID.randomUUID(), "PMS_MAIN"), body);
        assertFalse(ack.duplicate());
        assertEquals("PROCESSED", ack.status());
        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("update inbound_shipment set discrepancy_flag"),
                eq("UNMAPPED_LOCATION"), eq(ack.inboundShipmentId()));
        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("insert into inbound_shipment_line"),
                any(), eq(ack.inboundShipmentId()), eq(lineId), eq(1), eq("FG-MISSING"),
                any(), any(), any(), any(), any(), eq("EA"), any(), any(), eq(5),
                any(), any(), eq(false), eq("PENDING_MAPPING"));
    }

    @Test
    void dispatchIngestionWithSerialRequiredDetectsMissingSerial() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PmsLinkResolver resolver = mock(PmsLinkResolver.class);
        IntegrationProperties props = new IntegrationProperties();
        props.setEnabled(true);

        IntegrationPartnerInboundService inbound = new IntegrationPartnerInboundService(
                jdbc, props, JSON, resolver, mock(StockUnitRepository.class), CLOCK);

        UUID storeId = UUID.randomUUID();
        UUID variantId = UUID.randomUUID();
        UUID linkId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID shipmentId = UUID.randomUUID();
        UUID lineId = UUID.randomUUID();

        byte[] body = JSON.writeValueAsBytes(Map.of(
                "eventId", eventId,
                "eventType", "pms.shipment.dispatched",
                "eventVersion", 1,
                "payload", Map.of(
                        "shipment_id", shipmentId,
                        "shipment_no", "SHP/F1/2026/002",
                        "transfer_type", "INTERNAL_SAME_ENTITY",
                        "factory_ref", "FAC-1",
                        "ship_to_code", "JKT-01",
                        "dispatched_at", NOW.toString(),
                        "pallets", List.of(Map.of("pallet_id", UUID.randomUUID(), "pallet_code", "PLT-001")),
                        "lines", List.of(Map.of(
                                "line_id", lineId,
                                "line_no", 1,
                                "pms_item_code", "FG-TV-55",
                                "base_uom", "EA",
                                "qty_base", 2,
                                "serials", List.of("ONLY-ONE-SERIAL"))))));

        when(jdbc.update(org.mockito.ArgumentMatchers.contains("insert into integration_inbox_event"),
                eq(eventId), any(), eq("pms.shipment.dispatched"))).thenReturn(1);
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("from inbound_shipment where external_shipment_id"),
                eq(shipmentId))).thenReturn(List.of());
        when(resolver.resolveStoreId("JKT-01", "FAC-1")).thenReturn(Optional.of(storeId));
        when(resolver.resolveProductLink(eq("FG-TV-55"), any(), eq("FAC-1"), eq(storeId), any()))
                .thenReturn(Optional.of(new ResolvedProductLink(linkId, variantId, 1, 1, true, true)));

        InboundEventAck ack = inbound.receiveEvent(new AuthenticatedPartner(UUID.randomUUID(), "PMS_MAIN"), body);
        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("update inbound_shipment set discrepancy_flag"),
                eq("MISSING_SERIAL"), eq(ack.inboundShipmentId()));
        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("insert into inbound_shipment_line"),
                any(), eq(ack.inboundShipmentId()), eq(lineId), eq(1), eq("FG-TV-55"),
                any(), any(), any(), any(), eq("PLT-001"), eq("EA"), any(), any(), eq(2),
                eq(variantId), eq(linkId), eq(true), eq("PENDING_SERIALS"));
    }

    @Test
    void receiveLotTrackedLineExpandsDiscreteStockUnitsAndEnqueuesGoodsReceived() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PmsLinkResolver resolver = mock(PmsLinkResolver.class);
        IntegrationOutboxService outbox = mock(IntegrationOutboxService.class);
        StoreRepository storeRepo = mock(StoreRepository.class);
        ProductVariantRepository variantRepo = mock(ProductVariantRepository.class);
        StockUnitRepository stockUnitRepo = mock(StockUnitRepository.class);
        StockMovementRepository movementRepo = mock(StockMovementRepository.class);

        InboundShipmentReceiptService service = new InboundShipmentReceiptService(
                jdbc, resolver, outbox, storeRepo, variantRepo, stockUnitRepo, movementRepo, CLOCK);

        UUID shipmentLocalId = UUID.randomUUID();
        UUID extShipmentId = UUID.randomUUID();
        UUID lineLocalId = UUID.randomUUID();
        UUID extLineId = UUID.randomUUID();
        UUID storeId = UUID.randomUUID();
        UUID variantId = UUID.randomUUID();
        UUID linkId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        Store store = new Store();
        store.setCode("JKT-01");
        store.setName("Jakarta Flagship");
        store.setLegalEntityId(Store.DEFAULT_LEGAL_ENTITY_ID);
        when(storeRepo.findById(storeId)).thenReturn(Optional.of(store));

        ProductVariant variant = new ProductVariant();
        variant.setSku("TV-55-4K");
        variant.setVariantName("Smart TV 55");
        when(variantRepo.findById(variantId)).thenReturn(Optional.of(variant));

        when(stockUnitRepo.save(any(StockUnit.class))).thenAnswer(inv -> inv.getArgument(0));
        when(movementRepo.save(any(StockMovement.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> headRow = new java.util.HashMap<>();
        headRow.put("id", shipmentLocalId);
        headRow.put("external_shipment_id", extShipmentId);
        headRow.put("external_shipment_no", "SHP/FAC-1/2026/009");
        headRow.put("partner_code", "PMS_MAIN");
        headRow.put("factory_ref", "FAC-1");
        headRow.put("ship_to_code", "JKT-01");
        headRow.put("ship_to_name", "Jakarta Flagship");
        headRow.put("store_id", storeId);
        headRow.put("store_code", "JKT-01");
        headRow.put("store_name", "Jakarta Flagship");
        headRow.put("status", "EXPECTED");
        headRow.put("discrepancy_flag", "NONE");
        headRow.put("transfer_type", "INTERNAL_SAME_ENTITY");
        headRow.put("from_legal_entity_ref", "LE-FAC");
        headRow.put("to_legal_entity_ref", "DEFAULT");
        headRow.put("intercompany_acknowledged", false);
        headRow.put("dispatched_at", Timestamp.from(NOW.minusSeconds(600)));

        InboundShipmentLineDetail mappedLine = new InboundShipmentLineDetail(
                lineLocalId, extLineId, 1, "FG-TV-55", "1234567890123", "LOT-202612-001",
                NOW.minusSeconds(3600), null, "PLT-009", "EA",
                new BigDecimal("3.0000"), BigDecimal.ONE, 3, 0, 0, null,
                variantId, "TV-55-4K", "Smart TV 55", linkId, false, "MAPPED", List.of());

        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("from inbound_shipment s"), eq(shipmentLocalId)))
                .thenReturn(List.of(headRow));
        when(jdbc.query(org.mockito.ArgumentMatchers.contains("from inbound_shipment_line l"),
                org.mockito.ArgumentMatchers.<RowMapper<InboundShipmentLineDetail>>any(), eq(shipmentLocalId)))
                .thenReturn(List.of(mappedLine));
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("select status, qty_received"), eq(shipmentLocalId)))
                .thenReturn(List.of(Map.of("status", "RECEIVED", "qty_received", 3, "qty_rejected", 0, "qty_expected", 3)));
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("select code from legal_entity"), eq(String.class), eq(Store.DEFAULT_LEGAL_ENTITY_ID)))
                .thenReturn(List.of("DEFAULT"));

        ReceiveInboundShipmentRequest req = new ReceiveInboundShipmentRequest(
                false, "Checked OK", List.of(new ReceiveInboundLineCommand(lineLocalId, 3, 0, null, List.of())));

        service.receiveShipment(shipmentLocalId, req, actorId);

        ArgumentCaptor<StockUnit> unitCaptor = ArgumentCaptor.forClass(StockUnit.class);
        verify(stockUnitRepo, times(3)).save(unitCaptor.capture());
        List<StockUnit> savedUnits = unitCaptor.getAllValues();
        assertEquals(3, savedUnits.size());
        for (int i = 0; i < 3; i++) {
            StockUnit u = savedUnits.get(i);
            assertEquals("PMS", u.getSourceSystem());
            assertEquals(extShipmentId, u.getExternalShipmentId());
            assertEquals(extLineId, u.getExternalShipmentLineId());
            assertEquals(i, u.getExternalShipmentUnitIndex());
            assertEquals("LOT-202612-001", u.getExternalLotNo());
            assertEquals("PLT-009", u.getExternalPalletCode());
            assertEquals("FG-TV-55", u.getExternalItemCode());
            assertEquals("FAC-1", u.getExternalFactoryRef());
        }

        ArgumentCaptor<StockMovement> mvCaptor = ArgumentCaptor.forClass(StockMovement.class);
        verify(movementRepo, times(3)).save(mvCaptor.capture());
        assertEquals(MovementType.RECEIVING, mvCaptor.getValue().getMovementType());
        assertEquals("PMS_INBOUND_SHIPMENT", mvCaptor.getValue().getReferenceType());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(outbox).enqueue(eq("PMS_MAIN"), eq("sms.goods.received"), eq(1),
                eq("inbound_shipment"), eq(extShipmentId), eq(1), any(), payloadCaptor.capture());
        Map<String, Object> emitted = payloadCaptor.getValue();
        assertEquals(extShipmentId, emitted.get("shipment_id"));
        assertEquals("JKT-01", emitted.get("receiver_location_ref"));
        assertEquals("DEFAULT", emitted.get("receiver_legal_entity_ref"));
        assertNotNull(emitted.get("external_receipt_no"));
    }

    @Test
    void intercompanyShipmentRequiresAcknowledgementAndPendingMappingBlocksReceive() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        StoreRepository storeRepo = mock(StoreRepository.class);
        InboundShipmentReceiptService service = new InboundShipmentReceiptService(
                jdbc, mock(PmsLinkResolver.class), mock(IntegrationOutboxService.class),
                storeRepo, mock(ProductVariantRepository.class), mock(StockUnitRepository.class),
                mock(StockMovementRepository.class), CLOCK);

        UUID shipmentId = UUID.randomUUID();
        UUID storeId = UUID.randomUUID();
        UUID lineId = UUID.randomUUID();

        Map<String, Object> intercompanyRow = new java.util.HashMap<>();
        intercompanyRow.put("id", shipmentId);
        intercompanyRow.put("external_shipment_id", UUID.randomUUID());
        intercompanyRow.put("external_shipment_no", "SHP/IC/001");
        intercompanyRow.put("partner_code", "PMS_MAIN");
        intercompanyRow.put("ship_to_code", "JKT-01");
        intercompanyRow.put("store_id", storeId);
        intercompanyRow.put("status", "EXPECTED");
        intercompanyRow.put("discrepancy_flag", "UNMAPPED");
        intercompanyRow.put("transfer_type", "INTERCOMPANY");
        intercompanyRow.put("intercompany_acknowledged", false);

        InboundShipmentLineDetail pendingLine = new InboundShipmentLineDetail(
                lineId, UUID.randomUUID(), 1, "FG-NEW", null, null, null, null, null,
                "EA", BigDecimal.ONE, BigDecimal.ONE, 1, 0, 0, null,
                null, null, null, null, false, "PENDING_MAPPING", List.of());

        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("from inbound_shipment s"), eq(shipmentId)))
                .thenReturn(List.of(intercompanyRow));
        when(jdbc.query(org.mockito.ArgumentMatchers.contains("from inbound_shipment_line l"),
                org.mockito.ArgumentMatchers.<RowMapper<InboundShipmentLineDetail>>any(), eq(shipmentId)))
                .thenReturn(List.of(pendingLine));
        when(storeRepo.findById(storeId)).thenReturn(Optional.of(new Store()));

        ReceiveInboundShipmentRequest noIcAck = new ReceiveInboundShipmentRequest(
                false, null, List.of(new ReceiveInboundLineCommand(lineId, 1, 0, null, List.of())));
        assertThrows(BusinessRuleException.class,
                () -> service.receiveShipment(shipmentId, noIcAck, UUID.randomUUID()));

        ReceiveInboundShipmentRequest withIcAck = new ReceiveInboundShipmentRequest(
                true, null, List.of(new ReceiveInboundLineCommand(lineId, 1, 0, null, List.of())));
        assertThrows(BusinessRuleException.class,
                () -> service.receiveShipment(shipmentId, withIcAck, UUID.randomUUID()));

        verify(storeRepo, never()).save(any());
    }
}
