package com.sms.costing;

import com.sms.costing.CostingDtos.MarginRecordDto;
import com.sms.costing.CostingDtos.ProfitabilityReportDto;
import com.sms.costing.CostingDtos.UnitCostBasisDto;
import com.sms.costing.MarginCalculator.MarginMetrics;
import com.sms.foundation.store.Store;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Append-only commercial margin ledger (ADR-018 §4.10 / §15.1–§15.3).
 * Creates margin_record rows at actual delivery or pickup handover and appends
 * adjustment rows (supersedes_id) when PMS finalizes or corrects manufacturing costs.
 */
@Service
@RequiredArgsConstructor
public class MarginRecognitionService implements MarginRecognitionHook {

    private final JdbcTemplate jdbc;
    private final UnitCostBasisService costBasisService;
    private final Clock clock;

    @Override
    @Transactional
    public void onDeliveryItemDelivered(UUID deliveryItemId,
                                        UUID stockUnitId,
                                        UUID salesOrderItemId,
                                        UUID storeId,
                                        UUID sellerLegalEntityId,
                                        BigDecimal grossPrice,
                                        BigDecimal financingComponent,
                                        BigDecimal netPrice) {
        insertInitialRecordIfAbsent(
                deliveryItemId, stockUnitId, salesOrderItemId, storeId,
                sellerLegalEntityId != null ? sellerLegalEntityId : Store.DEFAULT_LEGAL_ENTITY_ID,
                "DELIVERY_DELIVERED", grossPrice, financingComponent, netPrice);
    }

    @Override
    @Transactional
    public void onStorefrontPickupHandover(UUID fulfillmentGroupId, UUID salesOrderId) {
        List<Map<String, Object>> allocatedUnits = jdbc.queryForList("""
                select soiu.stock_unit_id, soi.id as sales_order_item_id, soi.final_price, soi.payment_term_months,
                       so.store_id, st.legal_entity_id, so.order_discount_amount, so.total_amount
                  from sales_order_item_stock_unit soiu
                  join sales_order_item soi on soi.id = soiu.sales_order_item_id
                  join sales_order so on so.id = soi.sales_order_id
                  join store st on st.id = so.store_id
                 where so.id = ?
                   and soiu.released_at is null""", salesOrderId);

        for (Map<String, Object> row : allocatedUnits) {
            UUID stockUnitId = (UUID) row.get("stock_unit_id");
            UUID soItemId = (UUID) row.get("sales_order_item_id");
            UUID storeId = (UUID) row.get("store_id");
            UUID legalEntityId = (UUID) row.get("legal_entity_id");
            BigDecimal finalPrice = (BigDecimal) row.get("final_price");
            BigDecimal financing = computeFinancingShare(row);
            BigDecimal netPrice = MarginCalculator.netProductPrice(finalPrice, BigDecimal.ZERO, financing);

            insertInitialRecordIfAbsent(
                    fulfillmentGroupId, stockUnitId, soItemId, storeId,
                    legalEntityId != null ? legalEntityId : Store.DEFAULT_LEGAL_ENTITY_ID,
                    "PICKUP_HANDOVER", finalPrice, financing, netPrice);
        }
    }

    @Override
    @Transactional
    public void restateForSnapshot(UUID snapshotId, String reason) {
        List<Map<String, Object>> snapRows = jdbc.queryForList(
                "select id, factory_ref, pms_item_code, lot_no, serial_no from mfg_cost_snapshot where id = ?",
                snapshotId);
        if (snapRows.isEmpty()) {
            return;
        }
        Map<String, Object> snap = snapRows.get(0);
        String factoryRef = (String) snap.get("factory_ref");
        String itemCode = (String) snap.get("pms_item_code");
        String lotNo = (String) snap.get("lot_no");
        String serialNo = (String) snap.get("serial_no");

        // Find latest (un-superseded) margin records for matching PMS units
        List<Map<String, Object>> latestRecords = jdbc.queryForList("""
                select mr.*
                  from margin_record mr
                  join stock_unit su on su.id = mr.stock_unit_id
                 where not exists (select 1 from margin_record newer where newer.supersedes_id = mr.id)
                   and su.source_system = 'PMS'
                   and upper(su.external_item_code) = upper(?)
                   and (? is null or upper(su.external_factory_ref) = upper(?))
                   and (? is null or upper(su.external_lot_no) = upper(?))
                   and (? is null or upper(coalesce(su.external_serial_no, su.manufacturer_serial)) = upper(?))""",
                itemCode, factoryRef, factoryRef, lotNo, lotNo, serialNo, serialNo);

        for (Map<String, Object> prev : latestRecords) {
            UUID prevId = (UUID) prev.get("id");
            UUID stockUnitId = (UUID) prev.get("stock_unit_id");
            UnitCostBasisDto basis = costBasisService.resolveForStockUnit(stockUnitId);
            BigDecimal netPrice = (BigDecimal) prev.get("net_price");
            String priceCurrency = ((String) prev.get("price_currency")).trim();
            MarginMetrics metrics = MarginCalculator.compute(
                    netPrice, priceCurrency, basis.amountPerSalesUnit(), basis.currency(), basis.costStatus());

            jdbc.update("""
                    insert into margin_record (
                        id, stock_unit_id, lot_ref, sales_order_item_id, seller_legal_entity_id, store_id,
                        recorded_at, recognition_event, cost_origin, cost_type, cost_status, estimate_basis,
                        cost_snapshot_id, cost_snapshot_version, cost_amount, cost_currency,
                        reporting_currency, gross_price, financing_component, net_price, price_currency,
                        fulfillment_ref, gross_margin_amount, gross_margin_pct, markup_pct,
                        calculation_version, calculated_by, supersedes_id, adjustment_reason
                    ) values (?, ?, ?, ?, ?, ?, ?, 'RESTATEMENT', ?, ?, ?, ?, ?, ?, ?, ?, 'IDR', ?, ?, ?, ?, ?, ?, ?, ?, 'v1', 'SYSTEM', ?, ?)""",
                    UUID.randomUUID(),
                    stockUnitId,
                    prev.get("lot_ref"),
                    prev.get("sales_order_item_id"),
                    prev.get("seller_legal_entity_id"),
                    prev.get("store_id"),
                    Timestamp.from(clock.instant()),
                    basis.origin(),
                    basis.costType(),
                    basis.costStatus(),
                    basis.estimateBasis(),
                    "PMS_SNAPSHOT".equals(basis.source()) ? basis.sourceRef() : snapshotId,
                    basis.sourceVersion(),
                    basis.amountPerSalesUnit(),
                    basis.currency(),
                    prev.get("gross_price"),
                    prev.get("financing_component"),
                    netPrice,
                    priceCurrency,
                    prev.get("fulfillment_ref"),
                    metrics.grossMarginAmount(),
                    metrics.grossMarginPct(),
                    metrics.markupPct(),
                    prevId,
                    reason);
        }
    }

    @Transactional(readOnly = true)
    public List<MarginRecordDto> listMarginRecords(String viewMode, UUID storeId, String origin, String costStatus) {
        boolean asAdjusted = !"AS_RECORDED".equalsIgnoreCase(viewMode);
        String normOrigin = blankToNull(origin);
        String normStatus = blankToNull(costStatus);

        String filterSql = asAdjusted
                ? "and not exists (select 1 from margin_record newer where newer.supersedes_id = mr.id)"
                : "and mr.supersedes_id is null";

        return jdbc.query("""
                select mr.*, st.code as store_code
                  from margin_record mr
                  join store st on st.id = mr.store_id
                 where (? is null or mr.store_id = cast(? as uuid))
                   and (? is null or mr.cost_origin = ?)
                   and (? is null or mr.cost_status = ?)
                   """ + filterSql + """
                 order by mr.recorded_at desc
                 limit 200""",
                (rs, rowNum) -> new MarginRecordDto(
                        UUID.fromString(rs.getString("id")),
                        UUID.fromString(rs.getString("stock_unit_id")),
                        rs.getString("lot_ref"),
                        UUID.fromString(rs.getString("sales_order_item_id")),
                        UUID.fromString(rs.getString("seller_legal_entity_id")),
                        UUID.fromString(rs.getString("store_id")),
                        rs.getString("store_code"),
                        rs.getTimestamp("recorded_at").toInstant(),
                        rs.getString("recognition_event"),
                        rs.getString("cost_origin"),
                        rs.getString("cost_type"),
                        rs.getString("cost_status"),
                        rs.getString("estimate_basis"),
                        toUuid(rs.getString("cost_snapshot_id")),
                        (Integer) rs.getObject("cost_snapshot_version"),
                        rs.getBigDecimal("cost_amount"),
                        trimOrNull(rs.getString("cost_currency")),
                        rs.getBigDecimal("gross_price"),
                        rs.getBigDecimal("financing_component"),
                        rs.getBigDecimal("net_price"),
                        rs.getString("price_currency").trim(),
                        UUID.fromString(rs.getString("fulfillment_ref")),
                        rs.getBigDecimal("gross_margin_amount"),
                        rs.getBigDecimal("gross_margin_pct"),
                        rs.getBigDecimal("markup_pct"),
                        toUuid(rs.getString("supersedes_id")),
                        rs.getString("adjustment_reason")),
                storeId != null ? storeId.toString() : null,
                storeId != null ? storeId.toString() : null,
                normOrigin, normOrigin,
                normStatus, normStatus);
    }

    @Transactional(readOnly = true)
    public ProfitabilityReportDto profitabilityReport(String viewMode, UUID storeId, String origin) {
        List<MarginRecordDto> records = listMarginRecords(viewMode, storeId, origin, null);
        long knownCount = 0;
        long estimatedCount = 0;
        long unknownCount = 0;
        BigDecimal knownNet = BigDecimal.ZERO;
        BigDecimal knownCost = BigDecimal.ZERO;
        BigDecimal knownMargin = BigDecimal.ZERO;
        BigDecimal indicativeMargin = BigDecimal.ZERO;

        for (MarginRecordDto r : records) {
            if ("KNOWN".equals(r.costStatus())) {
                knownCount++;
                knownNet = knownNet.add(r.netPrice());
                if (r.costAmount() != null) knownCost = knownCost.add(r.costAmount());
                if (r.grossMarginAmount() != null) knownMargin = knownMargin.add(r.grossMarginAmount());
            } else if ("ESTIMATED".equals(r.costStatus())) {
                estimatedCount++;
                if (r.grossMarginAmount() != null) indicativeMargin = indicativeMargin.add(r.grossMarginAmount());
            } else {
                unknownCount++;
            }
        }
        BigDecimal knownMarginPct = knownNet.compareTo(BigDecimal.ZERO) > 0
                ? knownMargin.multiply(new BigDecimal("100")).divide(knownNet, 4, RoundingMode.HALF_UP)
                : null;

        return new ProfitabilityReportDto(
                "AS_RECORDED".equalsIgnoreCase(viewMode) ? "AS_RECORDED" : "AS_ADJUSTED",
                records.size(),
                knownCount,
                estimatedCount,
                unknownCount,
                knownNet.setScale(2, RoundingMode.HALF_UP),
                knownCost.setScale(2, RoundingMode.HALF_UP),
                knownMargin.setScale(2, RoundingMode.HALF_UP),
                knownMarginPct,
                indicativeMargin.setScale(2, RoundingMode.HALF_UP));
    }

    private void insertInitialRecordIfAbsent(UUID fulfillmentRef,
                                             UUID stockUnitId,
                                             UUID salesOrderItemId,
                                             UUID storeId,
                                             UUID sellerLegalEntityId,
                                             String recognitionEvent,
                                             BigDecimal grossPrice,
                                             BigDecimal financingComponent,
                                             BigDecimal netPrice) {
        Integer existing = jdbc.queryForObject("""
                select count(*) from margin_record
                 where fulfillment_ref = ? and stock_unit_id = ? and supersedes_id is null""",
                Integer.class, fulfillmentRef, stockUnitId);
        if (existing != null && existing > 0) {
            return;
        }

        UnitCostBasisDto basis = costBasisService.resolveForStockUnit(stockUnitId);
        BigDecimal financing = financingComponent == null ? BigDecimal.ZERO : financingComponent;
        BigDecimal net = netPrice != null ? netPrice : MarginCalculator.netProductPrice(grossPrice, BigDecimal.ZERO, financing);
        MarginMetrics metrics = MarginCalculator.compute(
                net, "IDR", basis.amountPerSalesUnit(), basis.currency(), basis.costStatus());

        UUID snapshotId = "PMS_SNAPSHOT".equals(basis.source()) ? basis.sourceRef() : null;
        UUID openingId = "OPENING_ENTRY".equals(basis.source()) ? basis.sourceRef() : null;
        UUID receiptItemId = "RECEIPT".equals(basis.source()) ? basis.sourceRef() : null;

        jdbc.update("""
                insert into margin_record (
                    id, stock_unit_id, sales_order_item_id, seller_legal_entity_id, store_id,
                    recorded_at, recognition_event, cost_origin, cost_type, cost_status, estimate_basis,
                    cost_snapshot_id, cost_snapshot_version, opening_cost_entry_id, receipt_item_id,
                    cost_amount, cost_currency, reporting_currency,
                    gross_price, financing_component, net_price, price_currency,
                    fulfillment_ref, gross_margin_amount, gross_margin_pct, markup_pct,
                    calculation_version, calculated_by
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'IDR', ?, ?, ?, 'IDR', ?, ?, ?, ?, 'v1', 'SYSTEM')
                on conflict (fulfillment_ref, stock_unit_id) where supersedes_id is null do nothing""",
                UUID.randomUUID(), stockUnitId, salesOrderItemId, sellerLegalEntityId, storeId,
                Timestamp.from(clock.instant()), recognitionEvent,
                basis.origin(), basis.costType(), basis.costStatus(), basis.estimateBasis(),
                snapshotId, basis.sourceVersion(), openingId, receiptItemId,
                basis.amountPerSalesUnit(), basis.currency(),
                grossPrice, financing, net, fulfillmentRef,
                metrics.grossMarginAmount(), metrics.grossMarginPct(), metrics.markupPct());
    }

    private static BigDecimal computeFinancingShare(Map<String, Object> row) {
        Object termObj = row.get("payment_term_months");
        if (termObj instanceof Number n && n.intValue() == 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.ZERO;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String trimOrNull(String s) {
        return s == null ? null : s.trim();
    }

    private static UUID toUuid(String raw) {
        return raw == null || raw.isBlank() ? null : UUID.fromString(raw);
    }
}
