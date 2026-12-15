package com.sms.costing;

import com.sms.common.web.BusinessRuleException;
import com.sms.common.web.NotFoundException;
import com.sms.costing.CostingDtos.CreateMarginPolicyRequest;
import com.sms.costing.CostingDtos.CreateOpeningCostRequest;
import com.sms.costing.CostingDtos.CreatePurchaseCostReferenceRequest;
import com.sms.costing.CostingDtos.MarginThresholdBandDto;
import com.sms.costing.CostingDtos.MarginThresholdPolicyDto;
import com.sms.costing.CostingDtos.OpeningCostEntryDto;
import com.sms.costing.CostingDtos.PurchaseCostReferenceDto;
import com.sms.costing.CostingDtos.ThresholdBandInput;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages SMS opening cost entries, purchase cost references, and configurable margin threshold policies.
 * Enforces ADR-018 maker != checker, evidence requirements, and manufactured ESTIMATED-only rules.
 */
@Service
@RequiredArgsConstructor
public class OpeningCostAndPolicyService {

    public record EvaluatedBand(
            UUID policyId,
            int policyVersion,
            Integer bandNo,
            String action,
            String workflowCode,
            String reason) { }

    private final JdbcTemplate jdbc;
    private final Clock clock;

    // ── Opening Cost Entries ─────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<OpeningCostEntryDto> listOpeningEntries() {
        return jdbc.query("""
                select oce.*, pv.sku as variant_sku
                  from opening_cost_entry oce
                  join product_variant pv on pv.id = oce.product_variant_id
                 order by oce.entered_at desc
                 limit 150""",
                (rs, rowNum) -> new OpeningCostEntryDto(
                        UUID.fromString(rs.getString("id")),
                        toUuid(rs.getString("stock_unit_id")),
                        rs.getString("factory_ref"),
                        rs.getString("pms_item_code"),
                        rs.getString("lot_no"),
                        UUID.fromString(rs.getString("product_variant_id")),
                        rs.getString("variant_sku"),
                        rs.getInt("qty"),
                        rs.getBigDecimal("amount_per_unit"),
                        rs.getString("currency").trim(),
                        rs.getString("cost_origin"),
                        rs.getString("cost_status"),
                        rs.getString("estimate_basis"),
                        rs.getDate("as_of").toLocalDate(),
                        rs.getString("evidence_ref"),
                        rs.getString("reason"),
                        UUID.fromString(rs.getString("entered_by")),
                        rs.getTimestamp("entered_at").toInstant(),
                        toUuid(rs.getString("approved_by")),
                        toInstant(rs.getTimestamp("approved_at")),
                        rs.getString("state")));
    }

    @Transactional
    public OpeningCostEntryDto createOpeningEntry(CreateOpeningCostRequest req, UUID actorId) {
        if ("MANUFACTURED".equalsIgnoreCase(req.costOrigin()) && !"ESTIMATED".equalsIgnoreCase(req.costStatus())) {
            throw new BusinessRuleException("Manufactured opening cost entries may only use costStatus = ESTIMATED (ADR-018 C3)");
        }
        if ("KNOWN".equalsIgnoreCase(req.costStatus()) && isBlank(req.evidenceRef())) {
            throw new BusinessRuleException("KNOWN opening cost requires evidenceRef");
        }
        if ("ESTIMATED".equalsIgnoreCase(req.costStatus()) && isBlank(req.estimateBasis())) {
            throw new BusinessRuleException("ESTIMATED opening cost requires estimateBasis");
        }
        if (req.amountPerUnit().compareTo(BigDecimal.ZERO) == 0 && !"ZERO_COST_DECLARED".equals(req.reason().trim())) {
            throw new BusinessRuleException("Explicit zero opening cost requires reason = ZERO_COST_DECLARED");
        }

        UUID id = UUID.randomUUID();
        String cur = isBlank(req.currency()) ? "IDR" : req.currency().trim().toUpperCase();
        jdbc.update("""
                insert into opening_cost_entry (
                    id, stock_unit_id, factory_ref, pms_item_code, lot_no,
                    product_variant_id, qty, amount_per_unit, currency,
                    cost_origin, cost_status, estimate_basis, as_of,
                    evidence_ref, reason, entered_by, entered_at, state
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT')""",
                id, req.stockUnitId(), blankToNull(req.factoryRef()), blankToNull(req.pmsItemCode()),
                blankToNull(req.lotNo()), req.productVariantId(),
                req.qty() != null ? req.qty() : 1,
                req.amountPerUnit(), cur,
                req.costOrigin().trim().toUpperCase(), req.costStatus().trim().toUpperCase(),
                blankToNull(req.estimateBasis()),
                Date.valueOf(req.asOf() != null ? req.asOf() : LocalDate.now()),
                blankToNull(req.evidenceRef()), req.reason().trim(),
                actorId, Timestamp.from(clock.instant()));

        return listOpeningEntries().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public OpeningCostEntryDto decideOpeningEntry(UUID id, boolean approve, UUID actorId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, state, entered_by from opening_cost_entry where id = ?", id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Opening cost entry not found: " + id);
        }
        Map<String, Object> row = rows.get(0);
        if (!"DRAFT".equals(row.get("state"))) {
            throw new BusinessRuleException("Opening cost entry is immutable once decided");
        }
        if (actorId != null && actorId.equals(row.get("entered_by"))) {
            throw new BusinessRuleException("Maker-checker violation: approver must differ from creator");
        }
        jdbc.update("""
                update opening_cost_entry
                   set state = ?,
                       approved_by = ?,
                       approved_at = ?
                 where id = ?""",
                approve ? "APPROVED" : "REJECTED", actorId, Timestamp.from(clock.instant()), id);

        return listOpeningEntries().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    // ── Purchase Cost References ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<PurchaseCostReferenceDto> listPurchaseReferences() {
        return jdbc.query("""
                select pcr.*, pv.sku as variant_sku
                  from purchase_cost_reference pcr
                  join product_variant pv on pv.id = pcr.product_variant_id
                 order by pcr.created_at desc
                 limit 150""",
                (rs, rowNum) -> new PurchaseCostReferenceDto(
                        UUID.fromString(rs.getString("id")),
                        UUID.fromString(rs.getString("product_variant_id")),
                        rs.getString("variant_sku"),
                        toUuid(rs.getString("supplier_id")),
                        rs.getBigDecimal("unit_cost"),
                        rs.getString("currency").trim(),
                        rs.getDate("effective_from").toLocalDate(),
                        rs.getString("source"),
                        rs.getString("source_ref"),
                        rs.getString("status"),
                        UUID.fromString(rs.getString("prepared_by")),
                        toUuid(rs.getString("approved_by")),
                        toInstant(rs.getTimestamp("approved_at")),
                        rs.getString("content_hash")));
    }

    @Transactional
    public PurchaseCostReferenceDto createPurchaseReference(CreatePurchaseCostReferenceRequest req, UUID actorId) {
        UUID id = UUID.randomUUID();
        String cur = isBlank(req.currency()) ? "IDR" : req.currency().trim().toUpperCase();
        LocalDate eff = req.effectiveFrom() != null ? req.effectiveFrom() : LocalDate.now();
        String hash = MarginCalculator.sha256Hex(
                req.productVariantId() + "|" + req.unitCost().toPlainString() + "|" + cur + "|" + eff + "|" + req.source());
        jdbc.update("""
                insert into purchase_cost_reference (
                    id, product_variant_id, supplier_id, unit_cost, currency, effective_from,
                    source, source_ref, status, prepared_by, content_hash
                ) values (?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?, ?)""",
                id, req.productVariantId(), req.supplierId(), req.unitCost(), cur, Date.valueOf(eff),
                req.source().trim().toUpperCase(), blankToNull(req.sourceRef()), actorId, hash);
        return listPurchaseReferences().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public PurchaseCostReferenceDto submitPurchaseReference(UUID id) {
        int updated = jdbc.update(
                "update purchase_cost_reference set status = 'SUBMITTED' where id = ? and status = 'DRAFT'", id);
        if (updated == 0) {
            throw new BusinessRuleException("Purchase cost reference not found or not in DRAFT status");
        }
        return listPurchaseReferences().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public PurchaseCostReferenceDto approvePurchaseReference(UUID id, boolean approve, UUID actorId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, status, prepared_by from purchase_cost_reference where id = ?", id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Purchase cost reference not found: " + id);
        }
        Map<String, Object> row = rows.get(0);
        if (!"SUBMITTED".equals(row.get("status"))) {
            throw new BusinessRuleException("Only SUBMITTED purchase cost references can be decided");
        }
        if (actorId != null && actorId.equals(row.get("prepared_by"))) {
            throw new BusinessRuleException("Maker-checker violation: approver must differ from preparer");
        }
        jdbc.update("""
                update purchase_cost_reference
                   set status = ?, approved_by = ?, approved_at = ?
                 where id = ?""",
                approve ? "APPROVED" : "DRAFT", actorId, Timestamp.from(clock.instant()), id);
        return listPurchaseReferences().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    // ── Margin Threshold Policies ────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<MarginThresholdPolicyDto> listPolicies() {
        return jdbc.query("select * from margin_threshold_policy order by precedence asc, created_at desc",
                (rs, rowNum) -> {
                    UUID pid = UUID.fromString(rs.getString("id"));
                    List<MarginThresholdBandDto> bands = jdbc.query(
                            "select * from margin_threshold_band where policy_id = ? order by band_no asc",
                            (brs, i) -> new MarginThresholdBandDto(
                                    UUID.fromString(brs.getString("id")),
                                    brs.getInt("band_no"),
                                    brs.getBigDecimal("lower_pct"),
                                    brs.getBigDecimal("upper_pct"),
                                    brs.getString("action"),
                                    brs.getString("workflow_code")),
                            pid);
                    return new MarginThresholdPolicyDto(
                            pid,
                            rs.getString("name"),
                            rs.getString("scope_type"),
                            toUuid(rs.getString("scope_ref")),
                            rs.getString("cost_origin"),
                            rs.getString("metric"),
                            rs.getString("on_unknown_cost"),
                            rs.getDate("effective_from").toLocalDate(),
                            rs.getString("status"),
                            rs.getInt("version"),
                            rs.getInt("precedence"),
                            UUID.fromString(rs.getString("prepared_by")),
                            toUuid(rs.getString("approved_by")),
                            toInstant(rs.getTimestamp("approved_at")),
                            rs.getString("content_hash"),
                            bands);
                });
    }

    @Transactional
    public MarginThresholdPolicyDto createPolicy(CreateMarginPolicyRequest req, UUID actorId) {
        UUID id = UUID.randomUUID();
        String origin = isBlank(req.costOrigin()) ? "ANY" : req.costOrigin().trim().toUpperCase();
        String onUnknown = isBlank(req.onUnknownCost()) ? "REQUIRE_APPROVAL" : req.onUnknownCost().trim().toUpperCase();
        LocalDate eff = req.effectiveFrom() != null ? req.effectiveFrom() : LocalDate.now();
        int precedence = req.precedence() != null ? req.precedence() : defaultPrecedence(req.scopeType());
        String hash = MarginCalculator.sha256Hex(req.name() + "|" + req.scopeType() + "|" + origin + "|" + req.bands().size());

        jdbc.update("""
                insert into margin_threshold_policy (
                    id, name, scope_type, scope_ref, cost_origin, metric, on_unknown_cost,
                    effective_from, status, version, precedence, prepared_by, content_hash
                ) values (?, ?, ?, ?, ?, 'GROSS_MARGIN_PCT', ?, ?, 'DRAFT', 1, ?, ?, ?)""",
                id, req.name().trim(), req.scopeType().trim().toUpperCase(), req.scopeRef(),
                origin, onUnknown, Date.valueOf(eff), precedence, actorId, hash);

        for (ThresholdBandInput b : req.bands()) {
            jdbc.update("""
                    insert into margin_threshold_band (id, policy_id, band_no, lower_pct, upper_pct, action, workflow_code)
                    values (?, ?, ?, ?, ?, ?, ?)""",
                    UUID.randomUUID(), id, b.bandNo(), b.lowerPct(), b.upperPct(),
                    b.action().trim().toUpperCase(), blankToNull(b.workflowCode()));
        }
        return listPolicies().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public MarginThresholdPolicyDto submitPolicy(UUID id) {
        int updated = jdbc.update(
                "update margin_threshold_policy set status = 'SUBMITTED' where id = ? and status = 'DRAFT'", id);
        if (updated == 0) {
            throw new BusinessRuleException("Policy not found or not in DRAFT status");
        }
        return listPolicies().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public MarginThresholdPolicyDto approvePolicy(UUID id, boolean approve, UUID actorId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, status, prepared_by from margin_threshold_policy where id = ?", id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Margin threshold policy not found: " + id);
        }
        Map<String, Object> row = rows.get(0);
        if (!"SUBMITTED".equals(row.get("status"))) {
            throw new BusinessRuleException("Only SUBMITTED policies can be decided");
        }
        if (actorId != null && actorId.equals(row.get("prepared_by"))) {
            throw new BusinessRuleException("Maker-checker violation: approver must differ from preparer");
        }
        jdbc.update("""
                update margin_threshold_policy
                   set status = ?, approved_by = ?, approved_at = ?
                 where id = ?""",
                approve ? "APPROVED" : "DRAFT", actorId, Timestamp.from(clock.instant()), id);
        return listPolicies().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public Optional<EvaluatedBand> evaluatePolicyBand(UUID variantId,
                                                      UUID storeId,
                                                      String costOrigin,
                                                      BigDecimal grossMarginPct,
                                                      String costStatus) {
        List<MarginThresholdPolicyDto> policies = listPolicies();
        MarginThresholdPolicyDto best = policies.stream()
                .filter(p -> "APPROVED".equals(p.status()))
                .filter(p -> !p.effectiveFrom().isAfter(LocalDate.now()))
                .filter(p -> "ANY".equals(p.costOrigin()) || p.costOrigin().equalsIgnoreCase(costOrigin))
                .filter(p -> matchesScope(p, variantId, storeId))
                .min((a, b) -> Integer.compare(scopeRank(a.scopeType()) * 1000 + a.precedence(),
                        scopeRank(b.scopeType()) * 1000 + b.precedence()))
                .orElse(null);

        if (best == null) {
            return Optional.empty();
        }
        if ("UNKNOWN".equals(costStatus) || "PENDING".equals(costStatus) || grossMarginPct == null) {
            return Optional.of(new EvaluatedBand(
                    best.id(), best.version(), null, best.onUnknownCost(), null, "COST_UNAVAILABLE"));
        }

        for (MarginThresholdBandDto band : best.bands()) {
            boolean lowerOk = band.lowerPct() == null || grossMarginPct.compareTo(band.lowerPct()) >= 0;
            boolean upperOk = band.upperPct() == null || grossMarginPct.compareTo(band.upperPct()) < 0;
            if (lowerOk && upperOk) {
                return Optional.of(new EvaluatedBand(
                        best.id(), best.version(), band.bandNo(), band.action(),
                        band.workflowCode(), "MARGIN_BAND_" + band.bandNo()));
            }
        }
        return Optional.of(new EvaluatedBand(best.id(), best.version(), null, "PASS", null, "NO_MATCHING_BAND"));
    }

    private static boolean matchesScope(MarginThresholdPolicyDto p, UUID variantId, UUID storeId) {
        return switch (p.scopeType()) {
            case "GLOBAL" -> true;
            case "VARIANT" -> variantId != null && variantId.equals(p.scopeRef());
            case "STORE" -> storeId != null && storeId.equals(p.scopeRef());
            default -> false;
        };
    }

    private static int scopeRank(String scopeType) {
        return switch (scopeType) {
            case "VARIANT" -> 1;
            case "CATEGORY", "BRAND" -> 2;
            case "STORE" -> 3;
            default -> 4;
        };
    }

    private static int defaultPrecedence(String scopeType) {
        return scopeRank(scopeType) * 10;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return isBlank(s) ? null : s.trim();
    }

    private static UUID toUuid(String raw) {
        return raw == null || raw.isBlank() ? null : UUID.fromString(raw);
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
