package com.sms.integration;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Resolves PMS destination codes and item/GTIN refs into SMS stores and product variants
 * via explicit pms_location_link and pms_product_link tables. Never auto-creates master records.
 */
@Service
@RequiredArgsConstructor
public class PmsLinkResolver {

    public record ResolvedProductLink(
            UUID linkId,
            UUID productVariantId,
            int qtyNumerator,
            int qtyDenominator,
            boolean serialRequired,
            boolean lotRequired) { }

    private final JdbcTemplate jdbc;

    public Optional<UUID> resolveStoreId(String shipToCode, String factoryRef) {
        if (shipToCode == null || shipToCode.isBlank()) {
            return Optional.empty();
        }
        String normalizedFactory = blankToNull(factoryRef);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select store_id
                  from pms_location_link
                 where status = 'ACTIVE'
                   and producer_system = 'PMS'
                   and upper(ship_to_code) = upper(?)
                   and (factory_ref is null
                        or (? is not null and upper(factory_ref) = upper(?)))
                 order by (case when factory_ref is not null then 0 else 1 end), created_at asc
                 limit 1""",
                shipToCode.trim(), normalizedFactory, normalizedFactory);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable((UUID) rows.get(0).get("store_id"));
    }

    public Optional<ResolvedProductLink> resolveProductLink(String pmsItemCode,
                                                            String gtin,
                                                            String factoryRef,
                                                            UUID storeId,
                                                            LocalDate asOf) {
        if (pmsItemCode == null || pmsItemCode.isBlank()) {
            return Optional.empty();
        }
        LocalDate effectiveDate = asOf != null ? asOf : LocalDate.now();
        String normItem = pmsItemCode.trim();
        String normGtin = blankToNull(gtin);
        String normFactory = blankToNull(factoryRef);

        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, product_variant_id, qty_numerator, qty_denominator, serial_required, lot_required
                  from pms_product_link
                 where status = 'ACTIVE'
                   and producer_system = 'PMS'
                   and (valid_from is null or valid_from <= ?)
                   and (valid_to is null or valid_to >= ?)
                   and (upper(producer_item_code) = upper(?)
                        or (? is not null and upper(producer_gtin) = upper(?)))
                   and (producer_factory_ref is null
                        or (? is not null and upper(producer_factory_ref) = upper(?)))
                   and (store_id is null
                        or (? is not null and store_id = cast(? as uuid)))
                 order by
                   (case when producer_factory_ref is not null then 0 else 1 end),
                   (case when store_id is not null then 0 else 1 end),
                   (case when upper(producer_item_code) = upper(?) then 0 else 1 end),
                   priority asc,
                   created_at asc
                 limit 1""",
                java.sql.Date.valueOf(effectiveDate),
                java.sql.Date.valueOf(effectiveDate),
                normItem,
                normGtin, normGtin,
                normFactory, normFactory,
                storeId != null ? storeId.toString() : null,
                storeId != null ? storeId.toString() : null,
                normItem);

        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> row = rows.get(0);
        return Optional.of(new ResolvedProductLink(
                (UUID) row.get("id"),
                (UUID) row.get("product_variant_id"),
                ((Number) row.get("qty_numerator")).intValue(),
                ((Number) row.get("qty_denominator")).intValue(),
                Boolean.TRUE.equals(row.get("serial_required")),
                Boolean.TRUE.equals(row.get("lot_required"))));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
