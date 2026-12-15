package com.sms.integration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ContractSchemasAndWireCompatibilityTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path EVENTS_DIR = Path.of("../../contracts/events");
    private static final Pattern FORBIDDEN_FINANCE =
            Pattern.compile("\"(unit_price|price_amount|valuation_amount|tax_amount|invoice_no)\"");

    private static final List<String> REQUIRED_FILES = List.of(
            "envelope.schema.json",
            "pms.shipment.dispatched.v1.schema.json",
            "pms.shipment.cancelled.v1.schema.json",
            "sms.goods.received.v1.schema.json",
            "sms.goods.rejected.v1.schema.json",
            "pms.cost.standard_revision.published.v1.schema.json",
            "pms.cost.production_finalized.v1.schema.json",
            "pms.cost.correction_published.v1.schema.json");

    @Test
    void contractsExistAndMatchWirePayloads() throws Exception {
        assertTrue(Files.isDirectory(EVENTS_DIR), "contracts/events directory must exist");
        for (String name : REQUIRED_FILES) {
            Path p = EVENTS_DIR.resolve(name);
            assertTrue(Files.exists(p), "Missing schema file: " + name);
            JsonNode node = JSON.readTree(Files.readString(p));
            assertTrue(node.path("$schema").asText().contains("json-schema.org"), name + " invalid $schema");
            assertTrue(node.path("required").isArray() && node.path("required").size() > 0,
                    name + " missing required fields array");
        }

        // A5 check on operational shipment schemas
        for (String s : List.of("pms.shipment.dispatched.v1.schema.json", "pms.shipment.cancelled.v1.schema.json")) {
            JsonNode tree = JSON.readTree(Files.readString(EVENTS_DIR.resolve(s)));
            assertFalse(FORBIDDEN_FINANCE.matcher(tree.path("properties").toString()).find(),
                    s + " must never contain pricing or tax properties");
        }

        UUID id = UUID.randomUUID();
        assertMatchesRequired("envelope.schema.json", JSON.valueToTree(Map.of(
                "eventId", id.toString(),
                "eventType", "sms.goods.received",
                "eventVersion", 1,
                "occurredAt", "2026-12-15T10:00:00Z",
                "producer", Map.of("system", "sms"),
                "correlationId", id.toString(),
                "aggregate", Map.of("type", "inbound_shipment", "id", id.toString(), "version", 1),
                "payload", Map.of("shipment_id", id.toString()))));

        assertMatchesRequired("pms.shipment.dispatched.v1.schema.json", JSON.valueToTree(Map.ofEntries(
                Map.entry("shipment_id", id.toString()),
                Map.entry("shipment_no", "SHP/FAC1/2026/0002"),
                Map.entry("transfer_type", "INTERCOMPANY"),
                Map.entry("from_legal_entity_ref", "TATA-MFG"),
                Map.entry("factory_ref", "FAC1"),
                Map.entry("ship_to_code", "JKT-01"),
                Map.entry("ship_to_name", "Jakarta Store"),
                Map.entry("ship_to_type", "STORE"),
                Map.entry("dispatched_at", "2026-12-15T10:00:00Z"),
                Map.entry("pallets", List.of()),
                Map.entry("lines", List.of(Map.of(
                        "line_id", id.toString(),
                        "line_no", 1,
                        "pms_item_code", "FG-TV-55",
                        "base_uom", "PCS",
                        "qty_base", 2,
                        "serials", List.of()))))));

        assertMatchesRequired("pms.shipment.cancelled.v1.schema.json",
                JSON.valueToTree(Map.of("shipment_id", id.toString())));

        assertMatchesRequired("sms.goods.received.v1.schema.json", JSON.valueToTree(Map.of(
                "shipment_id", id.toString(),
                "external_receipt_id", id.toString(),
                "external_receipt_no", "RCV-100",
                "receiver_location_ref", "JKT-01",
                "received_at", "2026-12-15T10:15:00Z",
                "lines", List.of(Map.of("line_id", id.toString(), "qty_received", 2)))));

        assertMatchesRequired("sms.goods.rejected.v1.schema.json", JSON.valueToTree(Map.of(
                "shipment_id", id.toString(),
                "external_receipt_id", id.toString(),
                "external_receipt_no", "RCV-101",
                "receiver_location_ref", "JKT-01",
                "received_at", "2026-12-15T10:20:00Z",
                "lines", List.of(Map.of("line_id", id.toString(), "qty_rejected", 2)))));

        String hash = "b".repeat(64);
        List<Map<String, Object>> elements = List.of(Map.of("element", "MATERIAL", "amount_per_base_uom", 150000));
        assertMatchesRequired("pms.cost.standard_revision.published.v1.schema.json", JSON.valueToTree(Map.ofEntries(
                Map.entry("cost_ref", id.toString()),
                Map.entry("revision_id", id.toString()),
                Map.entry("revision_no", 1),
                Map.entry("legal_entity_ref", "TATA"),
                Map.entry("factory_ref", "FAC1"),
                Map.entry("pms_item_code", "FG-TV-55"),
                Map.entry("base_uom", "PCS"),
                Map.entry("currency", "IDR"),
                Map.entry("effective_from", "2026-12-15"),
                Map.entry("costing_basis", "ASSEMBLED"),
                Map.entry("elements", elements),
                Map.entry("total_per_base_uom", 150000),
                Map.entry("content_hash", hash))));

        assertMatchesRequired("pms.cost.production_finalized.v1.schema.json", JSON.valueToTree(Map.ofEntries(
                Map.entry("cost_ref", id.toString()),
                Map.entry("production_cost_id", id.toString()),
                Map.entry("cost_version", 1),
                Map.entry("scope", "UNIT"),
                Map.entry("legal_entity_ref", "TATA"),
                Map.entry("factory_ref", "FAC1"),
                Map.entry("pms_item_code", "FG-TV-55"),
                Map.entry("qty_good", 2),
                Map.entry("base_uom", "PCS"),
                Map.entry("currency", "IDR"),
                Map.entry("elements", elements),
                Map.entry("cost_per_base_uom", 150000),
                Map.entry("content_hash", hash),
                Map.entry("completeness", "COMPLETE"))));

        assertMatchesRequired("pms.cost.correction_published.v1.schema.json", JSON.valueToTree(Map.ofEntries(
                Map.entry("cost_ref", id.toString()),
                Map.entry("target_type", "STANDARD_REVISION"),
                Map.entry("supersedes_version", 1),
                Map.entry("reason_code", "OVERHEAD_FIX"),
                Map.entry("corrected_at", "2026-12-15T12:00:00Z"),
                Map.entry("legal_entity_ref", "TATA"),
                Map.entry("factory_ref", "FAC1"),
                Map.entry("pms_item_code", "FG-TV-55"),
                Map.entry("base_uom", "PCS"),
                Map.entry("currency", "IDR"),
                Map.entry("elements", elements),
                Map.entry("content_hash", hash))));
    }

    private void assertMatchesRequired(String schemaFile, JsonNode sample) throws Exception {
        JsonNode schema = JSON.readTree(Files.readString(EVENTS_DIR.resolve(schemaFile)));
        for (JsonNode req : schema.get("required")) {
            String key = req.asText();
            assertTrue(sample.has(key), schemaFile + " required key missing from sample: " + key);
        }
    }
}
