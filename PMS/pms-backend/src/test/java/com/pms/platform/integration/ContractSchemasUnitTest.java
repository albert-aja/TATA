package com.pms.platform.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ContractSchemasUnitTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path EVENTS_DIR = Path.of("../../contracts/events");
    private static final Pattern FORBIDDEN_FINANCE =
            Pattern.compile("\"(unit_price|price_amount|valuation_amount|tax_amount|invoice_no)\"");

    private static final List<String> EXPECTED_SCHEMAS = List.of(
            "envelope.schema.json",
            "pms.shipment.dispatched.v1.schema.json",
            "pms.shipment.cancelled.v1.schema.json",
            "sms.goods.received.v1.schema.json",
            "sms.goods.rejected.v1.schema.json",
            "pms.cost.standard_revision.published.v1.schema.json",
            "pms.cost.production_finalized.v1.schema.json",
            "pms.cost.correction_published.v1.schema.json");

    @Test
    void allContractSchemasAreValidJsonWithRequiredEnvelopeOrPayloadFields() throws Exception {
        assertThat(Files.isDirectory(EVENTS_DIR)).isTrue();
        List<Path> schemas;
        try (Stream<Path> s = Files.list(EVENTS_DIR)) {
            schemas = s.filter(p -> p.getFileName().toString().endsWith(".schema.json")).sorted().toList();
        }
        assertThat(schemas).hasSize(EXPECTED_SCHEMAS.size());
        for (String name : EXPECTED_SCHEMAS) {
            assertThat(Files.exists(EVENTS_DIR.resolve(name))).as("missing schema %s", name).isTrue();
        }

        for (Path schemaFile : schemas) {
            JsonNode tree = JSON.readTree(Files.readString(schemaFile));
            assertThat(tree.path("$schema").asText()).contains("json-schema.org");
            assertThat(tree.path("required").isArray()).isTrue();
            assertThat(tree.path("required").size()).isGreaterThan(0);
        }

        // A5 guard: shipment schemas must never declare financial/tax fields
        for (String shipSchema : List.of(
                "pms.shipment.dispatched.v1.schema.json",
                "pms.shipment.cancelled.v1.schema.json")) {
            JsonNode tree = JSON.readTree(Files.readString(EVENTS_DIR.resolve(shipSchema)));
            assertThat(FORBIDDEN_FINANCE.matcher(tree.get("properties").toString()).find()).isFalse();
        }
    }

    @Test
    void wireEnvelopesAndPayloadsSatisfySchemaRequiredFields() throws Exception {
        UUID id = UUID.randomUUID();
        Map<String, Object> envelope = Map.of(
                "eventId", id.toString(),
                "eventType", "pms.shipment.dispatched",
                "eventVersion", 1,
                "occurredAt", "2026-12-15T10:00:00Z",
                "producer", Map.of("system", "pms"),
                "correlationId", id.toString(),
                "aggregate", Map.of("type", "SHIPMENT", "id", id.toString(), "version", 1),
                "payload", Map.of("shipment_id", id.toString()));
        assertHasRequiredFields("envelope.schema.json", JSON.valueToTree(envelope));

        assertHasRequiredFields("pms.shipment.dispatched.v1.schema.json", JSON.valueToTree(Map.ofEntries(
                Map.entry("shipment_id", id.toString()),
                Map.entry("shipment_no", "SHP/FAC1/2026/0001"),
                Map.entry("transfer_type", "INTERNAL_SAME_ENTITY"),
                Map.entry("from_legal_entity_ref", "TATA"),
                Map.entry("factory_ref", "FAC1"),
                Map.entry("ship_to_code", "JKT-01"),
                Map.entry("ship_to_name", "Jakarta Flagship"),
                Map.entry("ship_to_type", "STORE"),
                Map.entry("dispatched_at", "2026-12-15T10:00:00Z"),
                Map.entry("pallets", List.of()),
                Map.entry("lines", List.of(Map.of(
                        "line_id", id.toString(),
                        "line_no", 1,
                        "pms_item_code", "FG-TV-55",
                        "base_uom", "PCS",
                        "qty_base", 5,
                        "serials", List.of()))))));

        assertHasRequiredFields("pms.shipment.cancelled.v1.schema.json",
                JSON.valueToTree(Map.of("shipment_id", id.toString(), "reason", "Cancelled before pickup")));

        Map<String, Object> receiptLine = Map.of(
                "line_id", id.toString(),
                "qty_received", 5,
                "qty_rejected", 0);
        assertHasRequiredFields("sms.goods.received.v1.schema.json", JSON.valueToTree(Map.of(
                "shipment_id", id.toString(),
                "external_receipt_id", id.toString(),
                "external_receipt_no", "RCV-001",
                "receiver_location_ref", "JKT-01",
                "received_at", "2026-12-15T10:05:00Z",
                "lines", List.of(receiptLine))));

        assertHasRequiredFields("sms.goods.rejected.v1.schema.json", JSON.valueToTree(Map.of(
                "shipment_id", id.toString(),
                "external_receipt_id", id.toString(),
                "external_receipt_no", "RCV-001",
                "receiver_location_ref", "JKT-01",
                "received_at", "2026-12-15T10:05:00Z",
                "lines", List.of(Map.of("line_id", id.toString(), "qty_rejected", 5)))));

        String hash = "a".repeat(64);
        List<Map<String, Object>> elements = List.of(Map.of("element", "MATERIAL", "amount_per_base_uom", 100000));
        assertHasRequiredFields("pms.cost.standard_revision.published.v1.schema.json", JSON.valueToTree(Map.ofEntries(
                Map.entry("cost_ref", id.toString()),
                Map.entry("revision_id", id.toString()),
                Map.entry("revision_no", 1),
                Map.entry("legal_entity_ref", "TATA"),
                Map.entry("factory_ref", "FAC1"),
                Map.entry("pms_item_code", "FG-TV-55"),
                Map.entry("base_uom", "PCS"),
                Map.entry("currency", "IDR"),
                Map.entry("effective_from", "2026-12-15"),
                Map.entry("costing_basis", "MANUFACTURED"),
                Map.entry("elements", elements),
                Map.entry("total_per_base_uom", 100000),
                Map.entry("content_hash", hash))));

        assertHasRequiredFields("pms.cost.production_finalized.v1.schema.json", JSON.valueToTree(Map.ofEntries(
                Map.entry("cost_ref", id.toString()),
                Map.entry("production_cost_id", id.toString()),
                Map.entry("cost_version", 1),
                Map.entry("scope", "LOT"),
                Map.entry("legal_entity_ref", "TATA"),
                Map.entry("factory_ref", "FAC1"),
                Map.entry("pms_item_code", "FG-TV-55"),
                Map.entry("qty_good", 10),
                Map.entry("base_uom", "PCS"),
                Map.entry("currency", "IDR"),
                Map.entry("elements", elements),
                Map.entry("cost_per_base_uom", 100000),
                Map.entry("content_hash", hash),
                Map.entry("completeness", "COMPLETE"))));

        assertHasRequiredFields("pms.cost.correction_published.v1.schema.json", JSON.valueToTree(Map.ofEntries(
                Map.entry("cost_ref", id.toString()),
                Map.entry("target_type", "PRODUCTION_COST"),
                Map.entry("supersedes_version", 1),
                Map.entry("reason_code", "RATE_FIX"),
                Map.entry("corrected_at", "2026-12-15T11:00:00Z"),
                Map.entry("legal_entity_ref", "TATA"),
                Map.entry("factory_ref", "FAC1"),
                Map.entry("pms_item_code", "FG-TV-55"),
                Map.entry("base_uom", "PCS"),
                Map.entry("currency", "IDR"),
                Map.entry("elements", elements),
                Map.entry("content_hash", hash))));
    }

    private void assertHasRequiredFields(String schemaFileName, JsonNode instance) throws Exception {
        JsonNode schema = JSON.readTree(Files.readString(EVENTS_DIR.resolve(schemaFileName)));
        for (JsonNode req : schema.get("required")) {
            String field = req.asText();
            assertThat(instance.has(field))
                    .as("%s missing required field %s", schemaFileName, field)
                    .isTrue();
        }
    }
}
