package com.sms.costing;

import com.sms.common.web.NotFoundException;
import com.sms.costing.CostingDtos.ForwardCostReferenceDto;
import com.sms.costing.CostingDtos.UnitCostBasisDto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-model resolver for unit cost basis (ADR-018 §7) and forward cost reference (§15.2).
 *
 * Manufactured origin precedence:
 *   UNIT ACTUAL -> LOT ACTUAL -> non-transitioned approved OPENING_ENTRY -> STANDARD effective on lot date -> UNKNOWN (null).
 * Purchased origin precedence:
 *   Purchase receipt PO unit_cost -> approved OPENING_ENTRY -> UNKNOWN (null).
 * Never stores valuation on stock_unit and never defaults UNKNOWN to zero.
 */
@Service
@RequiredArgsConstructor
public class UnitCostBasisService {

    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public UnitCostBasisDto resolveForStockUnit(UUID stockUnitId) {
        List<Map<String, Object>> unitRows = jdbc.queryForList("""
                select id, product_variant_id, manufacturer_serial, source_system,
                       external_shipment_id, external_shipment_line_id,
                       external_lot_no, external_serial_no, external_item_code, external_factory_ref,
                       created_at
                  from stock_unit
                 where id = ?""", stockUnitId);
        if (unitRows.isEmpty()) {
            throw new NotFoundException("Stock unit not found: " + stockUnitId);
        }
        Map<String, Object> unit = unitRows.get(0);
        String sourceSystem = (String) unit.get("source_system");
        UUID variantId = (UUID) unit.get("product_variant_id");
        Instant unitCreatedAt = toInstant((Timestamp) unit.get("created_at"));

        if ("PMS".equalsIgnoreCase(sourceSystem)) {
            return resolveManufacturedUnit(stockUnitId, unit, variantId, unitCreatedAt);
        }
        return resolvePurchasedUnit(stockUnitId, variantId, unitCreatedAt);
    }

    @Transactional(readOnly = true)
    public ForwardCostReferenceDto resolveForwardCostReference(UUID variantId, UUID storeId, LocalDate asOf) {
        LocalDate effective = asOf != null ? asOf : LocalDate.now();
        // 1. Check latest approved standard PMS snapshot mapped via active pms_product_link
        List<Map<String, Object>> stdRows = jdbc.queryForList("""
                select s.id, s.source_cost_ref, s.cost_version, s.cost_per_base_uom, s.currency, s.effective_from,
                       (pl.qty_numerator::numeric / pl.qty_denominator::numeric) as ratio
                  from pms_product_link pl
                  join mfg_cost_snapshot s
                    on upper(s.pms_item_code) = upper(pl.producer_item_code)
                   and (pl.producer_factory_ref is null or upper(s.factory_ref) = upper(pl.producer_factory_ref))
                 where pl.status = 'ACTIVE'
                   and pl.product_variant_id = ?
                   and (pl.store_id is null or pl.store_id = ?)
                   and s.cost_type = 'STANDARD'
                   and (s.effective_from is null or s.effective_from <= ?)
                 order by s.effective_from desc nulls last, s.cost_version desc, pl.priority asc
                 limit 1""", variantId, storeId, Date.valueOf(effective));

        if (!stdRows.isEmpty()) {
            Map<String, Object> row = stdRows.get(0);
            BigDecimal ratio = (BigDecimal) row.get("ratio");
            BigDecimal perUnit = dividePerSalesUnit((BigDecimal) row.get("cost_per_base_uom"), ratio);
            return new ForwardCostReferenceDto(
                    "MANUFACTURED_STANDARD",
                    "ESTIMATED",
                    perUnit,
                    ((String) row.get("currency")).trim(),
                    (UUID) row.get("source_cost_ref"),
                    ((Number) row.get("cost_version")).intValue(),
                    toLocalDate((Date) row.get("effective_from")));
        }

        // 2. Check approved expected purchase_cost_reference
        List<Map<String, Object>> purRows = jdbc.queryForList("""
                select id, unit_cost, currency, effective_from
                  from purchase_cost_reference
                 where product_variant_id = ?
                   and status = 'APPROVED'
                   and effective_from <= ?
                 order by effective_from desc, created_at desc
                 limit 1""", variantId, Date.valueOf(effective));

        if (!purRows.isEmpty()) {
            Map<String, Object> row = purRows.get(0);
            return new ForwardCostReferenceDto(
                    "PURCHASED_EXPECTED",
                    "KNOWN",
                    (BigDecimal) row.get("unit_cost"),
                    ((String) row.get("currency")).trim(),
                    (UUID) row.get("id"),
                    1,
                    toLocalDate((Date) row.get("effective_from")));
        }

        // 3. Fallback: latest approved purchase order item unit cost
        List<Map<String, Object>> poRows = jdbc.queryForList("""
                select poi.id, poi.unit_cost, po.issued_at
                  from purchase_order_item poi
                  join purchase_order po on po.id = poi.purchase_order_id
                 where poi.product_variant_id = ?
                   and po.status = 'ISSUED'
                 order by coalesce(po.issued_at, po.created_at) desc
                 limit 1""", variantId);
        if (!poRows.isEmpty()) {
            Map<String, Object> row = poRows.get(0);
            Instant issued = toInstant((Timestamp) row.get("issued_at"));
            return new ForwardCostReferenceDto(
                    "PURCHASED_EXPECTED",
                    "KNOWN",
                    (BigDecimal) row.get("unit_cost"),
                    "IDR",
                    (UUID) row.get("id"),
                    1,
                    issued != null ? issued.atZone(ZoneOffset.UTC).toLocalDate() : effective);
        }

        return new ForwardCostReferenceDto("NONE", "UNKNOWN", null, "IDR", null, null, effective);
    }

    private UnitCostBasisDto resolveManufacturedUnit(UUID stockUnitId,
                                                     Map<String, Object> unit,
                                                     UUID variantId,
                                                     Instant unitCreatedAt) {
        String itemCode = (String) unit.get("external_item_code");
        String factoryRef = (String) unit.get("external_factory_ref");
        String lotNo = (String) unit.get("external_lot_no");
        String serial = firstNonBlank((String) unit.get("external_serial_no"), (String) unit.get("manufacturer_serial"));
        UUID extLineId = (UUID) unit.get("external_shipment_line_id");

        BigDecimal unitsPerBaseUom = BigDecimal.ONE;
        LocalDate lotEffectiveDate = unitCreatedAt != null ? unitCreatedAt.atZone(ZoneOffset.UTC).toLocalDate() : LocalDate.now();
        if (extLineId != null) {
            List<Map<String, Object>> lineRows = jdbc.queryForList("""
                    select units_per_base_uom, manufactured_at
                      from inbound_shipment_line
                     where external_line_id = ?""", extLineId);
            if (!lineRows.isEmpty()) {
                BigDecimal r = (BigDecimal) lineRows.get(0).get("units_per_base_uom");
                if (r != null && r.compareTo(BigDecimal.ZERO) > 0) {
                    unitsPerBaseUom = r;
                }
                Instant mfgAt = toInstant((Timestamp) lineRows.get(0).get("manufactured_at"));
                if (mfgAt != null) {
                    lotEffectiveDate = mfgAt.atZone(ZoneOffset.UTC).toLocalDate();
                }
            }
        }

        // 1. UNIT ACTUAL
        if (serial != null && itemCode != null) {
            List<Map<String, Object>> unitActual = jdbc.queryForList("""
                    select id, cost_version, cost_per_base_uom, currency, published_at
                      from mfg_cost_snapshot
                     where cost_type = 'ACTUAL'
                       and scope = 'UNIT'
                       and upper(pms_item_code) = upper(?)
                       and (factory_ref is null or upper(factory_ref) = upper(?))
                       and upper(serial_no) = upper(?)
                     order by cost_version desc, published_at desc
                     limit 1""", itemCode, factoryRef, serial);
            if (!unitActual.isEmpty()) {
                Map<String, Object> r = unitActual.get(0);
                return new UnitCostBasisDto(
                        stockUnitId, "MANUFACTURED", "ACTUAL", "KNOWN", null,
                        dividePerSalesUnit((BigDecimal) r.get("cost_per_base_uom"), unitsPerBaseUom),
                        ((String) r.get("currency")).trim(),
                        "PMS_SNAPSHOT", (UUID) r.get("id"),
                        ((Number) r.get("cost_version")).intValue(), lotEffectiveDate);
            }
        }

        // 2. LOT ACTUAL
        if (lotNo != null && itemCode != null) {
            List<Map<String, Object>> lotActual = jdbc.queryForList("""
                    select id, cost_version, cost_per_base_uom, currency, published_at
                      from mfg_cost_snapshot
                     where cost_type = 'ACTUAL'
                       and upper(pms_item_code) = upper(?)
                       and (factory_ref is null or upper(factory_ref) = upper(?))
                       and upper(lot_no) = upper(?)
                     order by cost_version desc, published_at desc
                     limit 1""", itemCode, factoryRef, lotNo);
            if (!lotActual.isEmpty()) {
                Map<String, Object> r = lotActual.get(0);
                return new UnitCostBasisDto(
                        stockUnitId, "MANUFACTURED", "ACTUAL", "KNOWN", null,
                        dividePerSalesUnit((BigDecimal) r.get("cost_per_base_uom"), unitsPerBaseUom),
                        ((String) r.get("currency")).trim(),
                        "PMS_SNAPSHOT", (UUID) r.get("id"),
                        ((Number) r.get("cost_version")).intValue(), lotEffectiveDate);
            }
        }

        // 3. Approved non-transitioned OPENING_ENTRY
        Optional<Map<String, Object>> openOpt = findActiveOpeningEntry(stockUnitId, variantId, factoryRef, itemCode, lotNo);
        if (openOpt.isPresent()) {
            Map<String, Object> o = openOpt.get();
            return new UnitCostBasisDto(
                    stockUnitId, "MANUFACTURED", "OPENING", "ESTIMATED",
                    (String) o.get("estimate_basis"),
                    (BigDecimal) o.get("amount_per_unit"),
                    ((String) o.get("currency")).trim(),
                    "OPENING_ENTRY", (UUID) o.get("id"), 1, toLocalDate((Date) o.get("as_of")));
        }

        // 4. STANDARD effective on or before lot manufactured_at (fallback receipt date)
        if (itemCode != null) {
            List<Map<String, Object>> std = jdbc.queryForList("""
                    select id, cost_version, cost_per_base_uom, currency, effective_from
                      from mfg_cost_snapshot
                     where cost_type = 'STANDARD'
                       and upper(pms_item_code) = upper(?)
                       and (factory_ref is null or upper(factory_ref) = upper(?))
                       and (effective_from is null or effective_from <= ?)
                     order by effective_from desc nulls last, cost_version desc
                     limit 1""", itemCode, factoryRef, Date.valueOf(lotEffectiveDate));
            if (!std.isEmpty()) {
                Map<String, Object> s = std.get(0);
                return new UnitCostBasisDto(
                        stockUnitId, "MANUFACTURED", "STANDARD", "ESTIMATED", "STANDARD_COST",
                        dividePerSalesUnit((BigDecimal) s.get("cost_per_base_uom"), unitsPerBaseUom),
                        ((String) s.get("currency")).trim(),
                        "PMS_SNAPSHOT", (UUID) s.get("id"),
                        ((Number) s.get("cost_version")).intValue(),
                        Optional.ofNullable(toLocalDate((Date) s.get("effective_from"))).orElse(lotEffectiveDate));
            }
        }

        return new UnitCostBasisDto(
                stockUnitId, "MANUFACTURED", "NONE", "PENDING", null, null, "IDR", "PMS_SNAPSHOT", null, null, lotEffectiveDate);
    }

    private UnitCostBasisDto resolvePurchasedUnit(UUID stockUnitId, UUID variantId, Instant unitCreatedAt) {
        LocalDate fallbackDate = unitCreatedAt != null ? unitCreatedAt.atZone(ZoneOffset.UTC).toLocalDate() : LocalDate.now();
        // Trace through RECEIVING stock_movement -> purchase_receipt -> purchase_order_item
        List<Map<String, Object>> receiptRows = jdbc.queryForList("""
                select pri.id as receipt_item_id, poi.unit_cost, coalesce(pr.received_at, sm.occurred_at) as cost_at
                  from stock_movement sm
                  join purchase_receipt pr on pr.id = sm.reference_id
                  join purchase_receipt_item pri on pri.purchase_receipt_id = pr.id
                  join purchase_order_item poi on poi.id = pri.purchase_order_item_id
                 where sm.stock_unit_id = ?
                   and sm.reference_type = 'PURCHASE_RECEIPT'
                   and poi.product_variant_id = ?
                 order by sm.occurred_at asc
                 limit 1""", stockUnitId, variantId);
        if (!receiptRows.isEmpty()) {
            Map<String, Object> r = receiptRows.get(0);
            Instant costAt = toInstant((Timestamp) r.get("cost_at"));
            return new UnitCostBasisDto(
                    stockUnitId, "PURCHASED", "ACQUISITION", "KNOWN", null,
                    (BigDecimal) r.get("unit_cost"), "IDR", "RECEIPT",
                    (UUID) r.get("receipt_item_id"), 1,
                    costAt != null ? costAt.atZone(ZoneOffset.UTC).toLocalDate() : fallbackDate);
        }

        Optional<Map<String, Object>> openOpt = findActiveOpeningEntry(stockUnitId, variantId, null, null, null);
        if (openOpt.isPresent()) {
            Map<String, Object> o = openOpt.get();
            return new UnitCostBasisDto(
                    stockUnitId, "PURCHASED", "OPENING",
                    (String) o.get("cost_status"), (String) o.get("estimate_basis"),
                    (BigDecimal) o.get("amount_per_unit"), ((String) o.get("currency")).trim(),
                    "OPENING_ENTRY", (UUID) o.get("id"), 1, toLocalDate((Date) o.get("as_of")));
        }

        return new UnitCostBasisDto(
                stockUnitId, "PURCHASED", "NONE", "UNKNOWN", null, null, "IDR", "RECEIPT", null, null, fallbackDate);
    }

    private Optional<Map<String, Object>> findActiveOpeningEntry(UUID stockUnitId,
                                                                 UUID variantId,
                                                                 String factoryRef,
                                                                 String itemCode,
                                                                 String lotNo) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select oce.*
                  from opening_cost_entry oce
                 where oce.state = 'APPROVED'
                   and not exists (
                       select 1 from cost_basis_transition cbt where cbt.from_opening_entry_id = oce.id
                   )
                   and (oce.stock_unit_id = ?
                        or (oce.stock_unit_id is null
                            and oce.product_variant_id = ?
                            and (oce.lot_no is null or upper(oce.lot_no) = upper(?))
                            and (oce.pms_item_code is null or upper(oce.pms_item_code) = upper(?))
                            and (oce.factory_ref is null or upper(oce.factory_ref) = upper(?))))
                 order by (case when oce.stock_unit_id is not null then 0 else 1 end), oce.approved_at desc
                 limit 1""",
                stockUnitId, variantId, lotNo, itemCode, factoryRef);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private static BigDecimal dividePerSalesUnit(BigDecimal costPerBase, BigDecimal unitsPerBase) {
        if (costPerBase == null) {
            return null;
        }
        BigDecimal divisor = unitsPerBase == null || unitsPerBase.compareTo(BigDecimal.ZERO) <= 0
                ? BigDecimal.ONE
                : unitsPerBase;
        return costPerBase.divide(divisor, 6, RoundingMode.HALF_UP);
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a.trim();
        if (b != null && !b.isBlank()) return b.trim();
        return null;
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static LocalDate toLocalDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }
}
