package com.sms.costing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sms.common.web.BusinessRuleException;
import com.sms.costing.CostingDtos.MarginThresholdBandDto;
import com.sms.costing.CostingDtos.MarginThresholdPolicyDto;
import com.sms.costing.CostingDtos.PriceApprovalCaseResponse;
import com.sms.costing.CostingDtos.PriceApprovalLineDto;
import com.sms.foundation.approval.ApprovalRequest;
import com.sms.foundation.approval.ApprovalRequestRepository;
import com.sms.foundation.approval.ApprovalRequestStepRepository;
import com.sms.foundation.approval.ApprovalService;
import com.sms.foundation.approval.ApprovalWorkflowRepository;
import com.sms.foundation.approval.ApprovalWorkflowStepRepository;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class PriceApprovalAndIsolationTest {

    private static final Instant NOW = Instant.parse("2026-12-15T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void marginPolicyEvaluatesBandsAndUnknownCostFallback() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        OpeningCostAndPolicyService svc = new OpeningCostAndPolicyService(jdbc, CLOCK);

        UUID policyId = UUID.randomUUID();
        MarginThresholdPolicyDto global = new MarginThresholdPolicyDto(
                policyId, "Default Policy", "GLOBAL", null, "ANY", "GROSS_MARGIN_PCT",
                "REQUIRE_APPROVAL", LocalDate.now().minusDays(1), "APPROVED", 1, 100,
                UUID.randomUUID(), UUID.randomUUID(), NOW, "hash",
                List.of(
                        new MarginThresholdBandDto(UUID.randomUUID(), 1, null, BigDecimal.ZERO, "BLOCK", "OWNER_ONLY"),
                        new MarginThresholdBandDto(UUID.randomUUID(), 2, BigDecimal.ZERO, new BigDecimal("10"), "REQUIRE_APPROVAL", "OWNER_ONLY"),
                        new MarginThresholdBandDto(UUID.randomUUID(), 3, new BigDecimal("10"), null, "PASS", null)));

        when(jdbc.query(org.mockito.ArgumentMatchers.contains("from margin_threshold_policy"),
                org.mockito.ArgumentMatchers.<RowMapper<MarginThresholdPolicyDto>>any()))
                .thenReturn(List.of(global));

        var blockBand = svc.evaluatePolicyBand(UUID.randomUUID(), UUID.randomUUID(), "PURCHASED", new BigDecimal("-2.5"), "KNOWN").orElseThrow();
        assertEquals("BLOCK", blockBand.action());

        var approveBand = svc.evaluatePolicyBand(UUID.randomUUID(), UUID.randomUUID(), "PURCHASED", new BigDecimal("8.0"), "KNOWN").orElseThrow();
        assertEquals("REQUIRE_APPROVAL", approveBand.action());

        var passBand = svc.evaluatePolicyBand(UUID.randomUUID(), UUID.randomUUID(), "PURCHASED", new BigDecimal("18.0"), "KNOWN").orElseThrow();
        assertEquals("PASS", passBand.action());

        var unknownBand = svc.evaluatePolicyBand(UUID.randomUUID(), UUID.randomUUID(), "PURCHASED", null, "UNKNOWN").orElseThrow();
        assertEquals("REQUIRE_APPROVAL", unknownBand.action());
        assertEquals("COST_UNAVAILABLE", unknownBand.reason());
    }

    @Test
    void redactsCostAndMarginFieldsWithoutMarginView() {
        PriceApprovalLineDto line = new PriceApprovalLineDto(
                UUID.randomUUID(), 1, UUID.randomUUID(), UUID.randomUUID(), 1, 0,
                new BigDecimal("1500000"), new BigDecimal("1200000"), BigDecimal.ZERO, new BigDecimal("1200000"), "IDR",
                "PURCHASED_EXPECTED", new BigDecimal("900000"), "IDR", "KNOWN", UUID.randomUUID(), 1,
                new BigDecimal("300000"), new BigDecimal("25.0000"), new BigDecimal("33.3333"),
                UUID.randomUUID(), 1, 3, "PASS", "[\"MARGIN_BAND_3\"]");

        PriceApprovalCaseResponse full = new PriceApprovalCaseResponse(
                UUID.randomUUID(), "PAC-001", UUID.randomUUID(), UUID.randomUUID(), "PENDING",
                List.of("NEGOTIATED_PRICE"), "OWNER_ONLY", UUID.randomUUID(), 1, NOW.plusSeconds(3600),
                UUID.randomUUID(), NOW, null, false, List.of(line), List.of());

        PriceApprovalCaseResponse redacted = full.redacted();
        assertTrue(redacted.marginDetailsRedacted());
        assertNull(redacted.workflowCode());
        assertEquals("REDACTED", redacted.lines().get(0).costBasisKind());
        assertNull(redacted.lines().get(0).costAmount());
        assertNull(redacted.lines().get(0).grossMarginPct());
    }

    @Test
    void genericApprovalControllerPathBlocksPriceApprovalCaseBypass() {
        ApprovalRequestRepository reqRepo = mock(ApprovalRequestRepository.class);
        ApprovalService approvalService = new ApprovalService(
                mock(ApprovalWorkflowRepository.class),
                mock(ApprovalWorkflowStepRepository.class),
                reqRepo,
                mock(ApprovalRequestStepRepository.class));

        UUID reqId = UUID.randomUUID();
        ApprovalRequest req = new ApprovalRequest();
        req.setReferenceType("PRICE_APPROVAL_CASE");
        when(reqRepo.findById(eq(reqId))).thenReturn(Optional.of(req));

        assertThrows(BusinessRuleException.class,
                () -> approvalService.decideStep(reqId, 1, UUID.randomUUID(), Set.of("OWNER"), true, "ok"));
    }

    @Test
    void commissionModuleNeverReferencesCostingOrMarginData() throws IOException {
        Path payrollDir = Path.of("src/main/java/com/sms/payroll");
        assertTrue(Files.exists(payrollDir));
        try (Stream<Path> files = Files.walk(payrollDir)) {
            List<Path> javaFiles = files.filter(p -> p.toString().endsWith(".java")).toList();
            assertFalse(javaFiles.isEmpty());
            for (Path f : javaFiles) {
                String content = Files.readString(f);
                assertFalse(content.contains("com.sms.costing"),
                        "Payroll/commission must not import com.sms.costing: " + f);
                assertFalse(content.contains("margin_record"),
                        "Payroll/commission must not query margin_record: " + f);
            }
        }
    }
}
