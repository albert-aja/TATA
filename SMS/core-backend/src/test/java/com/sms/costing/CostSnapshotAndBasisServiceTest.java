package com.sms.costing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sms.common.web.BusinessRuleException;
import com.sms.costing.CostingDtos.CreateOpeningCostRequest;
import com.sms.costing.CostingDtos.UnitCostBasisDto;
import com.sms.integration.IntegrationProperties;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

class CostSnapshotAndBasisServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-15T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final ObjectMapper JSON = new ObjectMapper();

    @SuppressWarnings("unchecked")
    @Test
    void ingestsUnitActualProductionSnapshotAndTriggersRestatement() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ObjectProvider<MarginRecognitionHook> hookProvider = mock(ObjectProvider.class);
        MarginRecognitionHook hook = mock(MarginRecognitionHook.class);
        when(hookProvider.getIfAvailable()).thenReturn(hook);

        CostSnapshotIngestionService service = new CostSnapshotIngestionService(
                jdbc, JSON, new IntegrationProperties(), hookProvider, CLOCK);

        UUID eventId = UUID.randomUUID();
        UUID costRef = UUID.randomUUID();
        JsonNode payload = JSON.readTree("""
                {
                  "cost_ref": "%s",
                  "production_cost_id": "%s",
                  "cost_version": 1,
                  "scope": "UNIT",
                  "legal_entity_ref": "LE-01",
                  "factory_ref": "FAC-1",
                  "pms_item_code": "FG-TV-55",
                  "lot_no": "LOT-01",
                  "manufactured_at": "2026-12-10T08:00:00Z",
                  "qty_good": 2,
                  "base_uom": "EA",
                  "currency": "IDR",
                  "cost_per_base_uom": 2500000,
                  "elements": [{"element": "MATERIAL", "amount_per_base_uom": 2000000}],
                  "units": [
                    {"serial_no": "SN-001", "unit_cost": 2490000},
                    {"serial_no": "SN-002", "unit_cost": 2510000}
                  ],
                  "content_hash": "%s",
                  "completeness": "COMPLETE"
                }""".formatted(costRef, costRef, "a".repeat(64)));

        when(jdbc.queryForList(contains("select id from mfg_cost_snapshot where event_id"), eq(eventId)))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("from opening_cost_entry"), any(), any(), any()))
                .thenReturn(List.of());

        UUID snapshotId = service.ingest(eventId, "pms.cost.production_finalized", payload);
        assertNotNull(snapshotId);

        verify(jdbc, times(2)).update(contains("insert into mfg_cost_snapshot ("), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(hook).restateForSnapshot(snapshotId, "COST_FINALIZED");
    }

    @Test
    void manufacturedUnitCostBasisAppliesPrecedenceAndZeroesNothingWhenPending() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UnitCostBasisService service = new UnitCostBasisService(jdbc);

        UUID stockUnitId = UUID.randomUUID();
        UUID variantId = UUID.randomUUID();
        UUID extLineId = UUID.randomUUID();
        UUID stdSnapId = UUID.randomUUID();

        Map<String, Object> unitRow = new java.util.HashMap<>();
        unitRow.put("id", stockUnitId);
        unitRow.put("product_variant_id", variantId);
        unitRow.put("manufacturer_serial", "SN-TV-99");
        unitRow.put("source_system", "PMS");
        unitRow.put("external_shipment_line_id", extLineId);
        unitRow.put("external_lot_no", "LOT-202612-01");
        unitRow.put("external_serial_no", "SN-TV-99");
        unitRow.put("external_item_code", "FG-TV-55");
        unitRow.put("external_factory_ref", "FAC-1");
        unitRow.put("created_at", Timestamp.from(NOW));

        when(jdbc.queryForList(contains("from stock_unit"), eq(stockUnitId))).thenReturn(List.of(unitRow));
        when(jdbc.queryForList(contains("from inbound_shipment_line"), eq(extLineId)))
                .thenReturn(List.of(Map.of("units_per_base_uom", new BigDecimal("2.000000"),
                        "manufactured_at", Timestamp.from(NOW.minusSeconds(86400)))));
        when(jdbc.queryForList(contains("cost_type = 'ACTUAL'"), eq("FG-TV-55"), eq("FAC-1"), any()))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("from opening_cost_entry"), any(), any(), any(), any(), any()))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("cost_type = 'STANDARD'"), eq("FG-TV-55"), eq("FAC-1"), any(Date.class)))
                .thenReturn(List.of(Map.of(
                        "id", stdSnapId,
                        "cost_version", 3,
                        "cost_per_base_uom", new BigDecimal("4000000.000000"),
                        "currency", "IDR",
                        "effective_from", Date.valueOf(LocalDate.of(2026, 12, 1)))));

        UnitCostBasisDto stdBasis = service.resolveForStockUnit(stockUnitId);
        assertEquals("MANUFACTURED", stdBasis.origin());
        assertEquals("STANDARD", stdBasis.costType());
        assertEquals("ESTIMATED", stdBasis.costStatus());
        assertEquals("STANDARD_COST", stdBasis.estimateBasis());
        // 4,000,000 per carton / 2 units per carton = 2,000,000 per sales unit
        assertEquals(new BigDecimal("2000000.000000"), stdBasis.amountPerSalesUnit());

        // When STANDARD is also missing, cost is PENDING with null amount (never 0)
        when(jdbc.queryForList(contains("cost_type = 'STANDARD'"), eq("FG-TV-55"), eq("FAC-1"), any(Date.class)))
                .thenReturn(List.of());
        UnitCostBasisDto pending = service.resolveForStockUnit(stockUnitId);
        assertEquals("PENDING", pending.costStatus());
        assertNull(pending.amountPerSalesUnit());
    }

    @Test
    void openingCostEnforcesManufacturedEstimatedOnlyAndMakerChecker() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        OpeningCostAndPolicyService svc = new OpeningCostAndPolicyService(jdbc, CLOCK);

        UUID variantId = UUID.randomUUID();
        UUID enterer = UUID.randomUUID();
        CreateOpeningCostRequest invalidMfgKnown = new CreateOpeningCostRequest(
                null, "FAC-1", "FG-1", "LOT-1", variantId, 1,
                new BigDecimal("500000"), "IDR", "MANUFACTURED", "KNOWN",
                null, LocalDate.now(), "INV-1", "Opening");
        assertThrows(BusinessRuleException.class, () -> svc.createOpeningEntry(invalidMfgKnown, enterer));

        UUID entryId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from opening_cost_entry where id"), eq(entryId)))
                .thenReturn(List.of(Map.of("id", entryId, "state", "DRAFT", "entered_by", enterer)));
        assertThrows(BusinessRuleException.class, () -> svc.decideOpeningEntry(entryId, true, enterer));
    }
}
