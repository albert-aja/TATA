package com.sms.costing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sms.common.web.BusinessRuleException;
import com.sms.common.web.NotFoundException;
import com.sms.costing.CostingDtos.ForwardCostReferenceDto;
import com.sms.costing.CostingDtos.OpenPriceApprovalCaseRequest;
import com.sms.costing.CostingDtos.PriceApprovalCaseResponse;
import com.sms.costing.CostingDtos.PriceApprovalEventDto;
import com.sms.costing.CostingDtos.PriceApprovalLineDto;
import com.sms.costing.MarginCalculator.MarginMetrics;
import com.sms.costing.OpeningCostAndPolicyService.EvaluatedBand;
import com.sms.foundation.approval.ApprovalRequest;
import com.sms.foundation.approval.ApprovalService;
import com.sms.foundation.approval.ApprovalStatus;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Backend-owned price approval case service (ADR-018 §16 / doc 03 §4.11).
 * Evaluates SO items against margin threshold policies, freezes inputs in insert-only lines,
 * enforces approver != submitter and MARGIN_OVERRIDE on BLOCK bands, and appends immutable audit events.
 */
@Service
@RequiredArgsConstructor
public class PriceApprovalCaseService {

    private final JdbcTemplate jdbc;
    private final UnitCostBasisService costBasisService;
    private final OpeningCostAndPolicyService policyService;
    private final ApprovalService approvalService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional
    public PriceApprovalCaseResponse openCase(OpenPriceApprovalCaseRequest req, UUID actorId) {
        List<Map<String, Object>> soRows = jdbc.queryForList("""
                select so.id, so.store_id, st.legal_entity_id, so.order_discount_amount
                  from sales_order so
                  join store st on st.id = so.store_id
                 where so.id = ?""", req.salesOrderId());
        if (soRows.isEmpty()) {
            throw new NotFoundException("Sales Order not found: " + req.salesOrderId());
        }
        Map<String, Object> so = soRows.get(0);
        UUID storeId = (UUID) so.get("store_id");
        UUID legalEntityId = (UUID) so.get("legal_entity_id");
        BigDecimal orderDiscount = (BigDecimal) so.get("order_discount_amount");

        List<Map<String, Object>> soItems = jdbc.queryForList("""
                select id, product_variant_id, quantity, payment_term_months, reference_price, final_price
                  from sales_order_item
                 where sales_order_id = ?""", req.salesOrderId());
        if (soItems.isEmpty()) {
            throw new BusinessRuleException("Sales Order has no items to evaluate");
        }

        UUID caseId = UUID.randomUUID();
        String caseNo = "PAC-" + caseId.toString().substring(0, 8).toUpperCase();
        Instant now = clock.instant();
        Instant validUntil = now.plus(7, ChronoUnit.DAYS);

        Set<String> reasons = new LinkedHashSet<>();
        if (orderDiscount != null && orderDiscount.compareTo(BigDecimal.ZERO) > 0) {
            reasons.add("ORDER_DISCOUNT");
        }

        String resolvedWorkflow = null;
        boolean anyRequiresApproval = false;
        boolean anyBlock = false;
        String aggregateStatus = "APPROVED";

        List<Map<String, Object>> lineInserts = new ArrayList<>();
        for (Map<String, Object> item : soItems) {
            UUID itemId = (UUID) item.get("id");
            UUID variantId = (UUID) item.get("product_variant_id");
            int qty = ((Number) item.get("quantity")).intValue();
            int term = ((Number) item.get("payment_term_months")).intValue();
            BigDecimal refPrice = (BigDecimal) item.get("reference_price");
            BigDecimal finalPrice = (BigDecimal) item.get("final_price");

            if (finalPrice.compareTo(refPrice) != 0) {
                reasons.add("NEGOTIATED_PRICE");
                anyRequiresApproval = true;
            }

            BigDecimal netPrice = MarginCalculator.netProductPrice(finalPrice, BigDecimal.ZERO, BigDecimal.ZERO);
            ForwardCostReferenceDto fwd = costBasisService.resolveForwardCostReference(variantId, storeId, LocalDate.now());
            MarginMetrics metrics = MarginCalculator.compute(
                    netPrice, "IDR", fwd.amountPerSalesUnit(), fwd.currency(), fwd.costStatus());

            String origin = "MANUFACTURED_STANDARD".equals(fwd.basisKind()) ? "MANUFACTURED" : "PURCHASED";
            Optional<EvaluatedBand> bandOpt = policyService.evaluatePolicyBand(
                    variantId, storeId, origin, metrics.grossMarginPct(), fwd.costStatus());

            String lineResult = "PASS";
            UUID policyId = null;
            Integer policyVer = null;
            Integer bandNo = null;
            List<String> lineReasons = new ArrayList<>();

            if (bandOpt.isPresent()) {
                EvaluatedBand eb = bandOpt.get();
                policyId = eb.policyId();
                policyVer = eb.policyVersion();
                bandNo = eb.bandNo();
                lineResult = eb.action();
                lineReasons.add(eb.reason());
                if ("BLOCK".equals(lineResult)) {
                    anyBlock = true;
                    anyRequiresApproval = true;
                    reasons.add("MARGIN_BELOW_THRESHOLD");
                } else if ("REQUIRE_APPROVAL".equals(lineResult)) {
                    anyRequiresApproval = true;
                    reasons.add("MARGIN_BELOW_THRESHOLD");
                }
                if (resolvedWorkflow == null && eb.workflowCode() != null) {
                    resolvedWorkflow = eb.workflowCode();
                }
            } else if (anyRequiresApproval) {
                lineResult = "REQUIRE_APPROVAL";
            }

            if ("UNKNOWN".equals(fwd.costStatus()) || "PENDING".equals(fwd.costStatus())) {
                reasons.add("COST_UNAVAILABLE");
            }

            String inputsHash = MarginCalculator.sha256Hex(
                    itemId + "|" + netPrice.toPlainString() + "|" + fwd.costStatus() + "|" + fwd.amountPerSalesUnit());

            Map<String, Object> li = new java.util.LinkedHashMap<>();
            li.put("id", UUID.randomUUID());
            li.put("itemId", itemId);
            li.put("variantId", variantId);
            li.put("qty", qty);
            li.put("term", term);
            li.put("refPrice", refPrice);
            li.put("finalPrice", finalPrice);
            li.put("netPrice", netPrice);
            li.put("fwd", fwd);
            li.put("metrics", metrics);
            li.put("policyId", policyId);
            li.put("policyVer", policyVer);
            li.put("bandNo", bandNo);
            li.put("lineResult", lineResult);
            li.put("reasonsJson", toJson(lineReasons));
            li.put("inputsHash", inputsHash);
            lineInserts.add(li);
        }

        UUID approvalReqId = null;
        if (anyRequiresApproval || anyBlock) {
            aggregateStatus = "PENDING";
            if (resolvedWorkflow != null) {
                try {
                    ApprovalRequest ar = approvalService.createRequest(
                            resolvedWorkflow, "PRICE_APPROVAL_CASE", caseId, actorId);
                    approvalReqId = ar.getId();
                } catch (Exception ignored) {
                    // Workflow code optional when store uses direct case decisions
                }
            }
        }

        String caseHash = MarginCalculator.sha256Hex(caseId + "|" + req.salesOrderId() + "|" + lineInserts.size());
        String[] reasonsArr = reasons.toArray(new String[0]);

        jdbc.update("""
                insert into price_approval_case (
                    id, case_no, sales_order_id, seller_legal_entity_id, store_id, status,
                    trigger_reasons, workflow_code, approval_request_id, evaluation_no,
                    valid_until, submitted_by, submitted_at, decided_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?)""",
                caseId, caseNo, req.salesOrderId(), legalEntityId, storeId, aggregateStatus,
                reasonsArr, resolvedWorkflow, approvalReqId,
                Timestamp.from(validUntil), actorId, Timestamp.from(now),
                "APPROVED".equals(aggregateStatus) ? Timestamp.from(now) : null);

        for (Map<String, Object> li : lineInserts) {
            ForwardCostReferenceDto fwd = (ForwardCostReferenceDto) li.get("fwd");
            MarginMetrics metrics = (MarginMetrics) li.get("metrics");
            jdbc.update("""
                    insert into price_approval_line (
                        id, case_id, evaluation_no, sales_order_item_id, product_variant_id, qty,
                        payment_term_months, reference_price, final_price, financing_component, product_net_price,
                        price_currency, cost_basis_kind, cost_amount, cost_currency, cost_status,
                        cost_source_ref, cost_source_version, cost_effective_date,
                        gross_margin_amount, gross_margin_pct, markup_pct,
                        threshold_policy_id, threshold_policy_version, band_no, line_result, reasons, inputs_hash
                    ) values (?, ?, 1, ?, ?, ?, ?, ?, ?, 0, ?, 'IDR', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)""",
                    li.get("id"), caseId, li.get("itemId"), li.get("variantId"), li.get("qty"),
                    li.get("term"), li.get("refPrice"), li.get("finalPrice"), li.get("netPrice"),
                    fwd.basisKind(), fwd.amountPerSalesUnit(), fwd.currency(), fwd.costStatus(),
                    fwd.sourceRef(), fwd.sourceVersion(),
                    fwd.effectiveDate() != null ? java.sql.Date.valueOf(fwd.effectiveDate()) : null,
                    metrics.grossMarginAmount(), metrics.grossMarginPct(), metrics.markupPct(),
                    li.get("policyId"), li.get("policyVer"), li.get("bandNo"),
                    li.get("lineResult"), li.get("reasonsJson"), li.get("inputsHash"));
        }

        appendEvent(caseId, 1, "SUBMITTED", actorId, Map.of("reasons", reasons), caseHash);
        appendEvent(caseId, 2, "EVALUATED", actorId, Map.of("status", aggregateStatus), caseHash);
        if ("APPROVED".equals(aggregateStatus)) {
            appendEvent(caseId, 3, "APPROVED", actorId, Map.of("autoPass", true), caseHash);
        }

        return getCase(caseId, true);
    }

    @Transactional(readOnly = true)
    public PriceApprovalCaseResponse getCase(UUID caseId, boolean canViewMargin) {
        List<Map<String, Object>> rows = jdbc.queryForList("select * from price_approval_case where id = ?", caseId);
        if (rows.isEmpty()) {
            throw new NotFoundException("Price approval case not found: " + caseId);
        }
        Map<String, Object> c = rows.get(0);

        List<PriceApprovalLineDto> lines = jdbc.query(
                "select * from price_approval_line where case_id = ? order by evaluation_no desc",
                (rs, i) -> new PriceApprovalLineDto(
                        UUID.fromString(rs.getString("id")),
                        rs.getInt("evaluation_no"),
                        UUID.fromString(rs.getString("sales_order_item_id")),
                        UUID.fromString(rs.getString("product_variant_id")),
                        rs.getInt("qty"),
                        rs.getInt("payment_term_months"),
                        rs.getBigDecimal("reference_price"),
                        rs.getBigDecimal("final_price"),
                        rs.getBigDecimal("financing_component"),
                        rs.getBigDecimal("product_net_price"),
                        rs.getString("price_currency").trim(),
                        rs.getString("cost_basis_kind"),
                        rs.getBigDecimal("cost_amount"),
                        rs.getString("cost_currency") != null ? rs.getString("cost_currency").trim() : null,
                        rs.getString("cost_status"),
                        toUuid(rs.getString("cost_source_ref")),
                        (Integer) rs.getObject("cost_source_version"),
                        rs.getBigDecimal("gross_margin_amount"),
                        rs.getBigDecimal("gross_margin_pct"),
                        rs.getBigDecimal("markup_pct"),
                        toUuid(rs.getString("threshold_policy_id")),
                        (Integer) rs.getObject("threshold_policy_version"),
                        (Integer) rs.getObject("band_no"),
                        rs.getString("line_result"),
                        rs.getString("reasons")),
                caseId);

        List<PriceApprovalEventDto> events = jdbc.query(
                "select * from price_approval_event where case_id = ? order by seq asc",
                (rs, i) -> new PriceApprovalEventDto(
                        UUID.fromString(rs.getString("id")),
                        rs.getInt("seq"),
                        rs.getString("event_type"),
                        toUuid(rs.getString("actor_id")),
                        rs.getTimestamp("at").toInstant(),
                        rs.getString("details")),
                caseId);

        List<String> triggerReasons = new ArrayList<>();
        Object rawReasons = c.get("trigger_reasons");
        if (rawReasons instanceof java.sql.Array sqlArr) {
            try {
                Object[] vals = (Object[]) sqlArr.getArray();
                for (Object v : vals) triggerReasons.add(String.valueOf(v));
            } catch (Exception ignored) { }
        }

        PriceApprovalCaseResponse full = new PriceApprovalCaseResponse(
                caseId,
                (String) c.get("case_no"),
                (UUID) c.get("sales_order_id"),
                (UUID) c.get("store_id"),
                (String) c.get("status"),
                triggerReasons,
                (String) c.get("workflow_code"),
                (UUID) c.get("approval_request_id"),
                ((Number) c.get("evaluation_no")).intValue(),
                ((Timestamp) c.get("valid_until")).toInstant(),
                (UUID) c.get("submitted_by"),
                ((Timestamp) c.get("submitted_at")).toInstant(),
                c.get("decided_at") != null ? ((Timestamp) c.get("decided_at")).toInstant() : null,
                false,
                lines,
                events);
        return canViewMargin ? full : full.redacted();
    }

    @Transactional
    public PriceApprovalCaseResponse decide(UUID caseId,
                                            int stepOrder,
                                            UUID actorId,
                                            Set<String> actingRoles,
                                            boolean hasMarginOverride,
                                            boolean approve,
                                            String comment) {
        PriceApprovalCaseResponse current = getCase(caseId, true);
        if (!"PENDING".equals(current.status())) {
            throw new BusinessRuleException("Case is not pending: " + current.status());
        }
        if (actorId != null && actorId.equals(current.submittedBy())) {
            throw new BusinessRuleException("Maker-checker violation: approver cannot be submitter");
        }
        boolean hasBlockLine = current.lines().stream().anyMatch(l -> "BLOCK".equals(l.lineResult()));
        if (approve && hasBlockLine && !hasMarginOverride) {
            throw new AccessDeniedException("BLOCK band requires MARGIN_OVERRIDE permission");
        }

        boolean finalizedApproved = approve;
        if (current.approvalRequestId() != null) {
            ApprovalRequest req = approvalService.decideStepForPriceApprovalCase(
                    current.approvalRequestId(), stepOrder, actorId, actingRoles, approve, comment);
            if (req.getStatus() == ApprovalStatus.PENDING) {
                finalizedApproved = false;
            }
        }

        String nextStatus = !approve ? "REJECTED" : (finalizedApproved ? "APPROVED" : "PENDING");
        jdbc.update("""
                update price_approval_case
                   set status = ?,
                       decided_at = ?
                 where id = ?""",
                nextStatus,
                "PENDING".equals(nextStatus) ? null : Timestamp.from(clock.instant()),
                caseId);

        int nextSeq = current.events().size() + 1;
        String eventType = !approve ? "REJECTED" : (finalizedApproved ? "APPROVED" : "STEP_DECIDED");
        appendEvent(caseId, nextSeq, eventType, actorId,
                Map.of("approve", approve, "comment", comment == null ? "" : comment),
                MarginCalculator.sha256Hex(caseId + "|" + eventType + "|" + nextSeq));

        return getCase(caseId, true);
    }

    @Transactional
    public PriceApprovalCaseResponse overrideCase(UUID caseId, UUID actorId, String reason) {
        PriceApprovalCaseResponse current = getCase(caseId, true);
        if (actorId != null && actorId.equals(current.submittedBy())) {
            throw new BusinessRuleException("Maker-checker violation: override actor cannot be submitter");
        }
        jdbc.update("update price_approval_case set status = 'APPROVED', decided_at = ? where id = ?",
                Timestamp.from(clock.instant()), caseId);
        int nextSeq = current.events().size() + 1;
        appendEvent(caseId, nextSeq, "OVERRIDE_APPLIED", actorId,
                Map.of("reason", reason), MarginCalculator.sha256Hex(caseId + "|OVERRIDE|" + reason));
        return getCase(caseId, true);
    }

    @Transactional
    public PriceApprovalCaseResponse revalidate(UUID caseId, UUID actorId) {
        PriceApprovalCaseResponse current = getCase(caseId, true);
        Instant now = clock.instant();
        boolean expired = now.isAfter(current.validUntil());
        String nextStatus = expired ? "REVALIDATION_REQUIRED" : current.status();
        if (expired) {
            jdbc.update("update price_approval_case set status = 'REVALIDATION_REQUIRED' where id = ?", caseId);
        }
        int nextSeq = current.events().size() + 1;
        String evType = expired ? "REVALIDATION_REQUIRED" : "REVALIDATED_OK";
        appendEvent(caseId, nextSeq, evType, actorId,
                Map.of("expired", expired, "status", nextStatus),
                MarginCalculator.sha256Hex(caseId + "|" + evType + "|" + nextSeq));
        return getCase(caseId, true);
    }

    private void appendEvent(UUID caseId, int seq, String eventType, UUID actorId, Object details, String hash) {
        jdbc.update("""
                insert into price_approval_event (id, case_id, seq, event_type, actor_id, at, details, inputs_hash)
                values (?, ?, ?, ?, ?, ?, ?::jsonb, ?)""",
                UUID.randomUUID(), caseId, seq, eventType, actorId,
                Timestamp.from(clock.instant()), toJson(details), hash);
    }

    private String toJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static UUID toUuid(String raw) {
        return raw == null || raw.isBlank() ? null : UUID.fromString(raw);
    }
}
