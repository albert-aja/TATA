package com.sms.costing;

import com.sms.common.security.SmsUserPrincipal;
import com.sms.costing.CostingDtos.CreateMarginPolicyRequest;
import com.sms.costing.CostingDtos.DecisionRequest;
import com.sms.costing.CostingDtos.MarginRecordDto;
import com.sms.costing.CostingDtos.MarginThresholdPolicyDto;
import com.sms.costing.CostingDtos.ProfitabilityReportDto;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Staff-only endpoints for realized retail margin records, profitability reports, and threshold policies. */
@RestController
@RequestMapping("/api/margins")
@RequiredArgsConstructor
public class MarginController {

    private final MarginRecognitionService marginService;
    private final OpeningCostAndPolicyService policyService;

    @GetMapping("/records")
    @PreAuthorize("hasAuthority('MARGIN_VIEW')")
    public List<MarginRecordDto> listRecords(@RequestParam(defaultValue = "AS_ADJUSTED") String viewMode,
                                             @RequestParam(required = false) UUID storeId,
                                             @RequestParam(required = false) String origin,
                                             @RequestParam(required = false) String costStatus) {
        return marginService.listMarginRecords(viewMode, storeId, origin, costStatus);
    }

    @GetMapping("/reports/profitability")
    @PreAuthorize("hasAuthority('MARGIN_ANALYZE')")
    public ProfitabilityReportDto profitabilityReport(@RequestParam(defaultValue = "AS_ADJUSTED") String viewMode,
                                                      @RequestParam(required = false) UUID storeId,
                                                      @RequestParam(required = false) String origin) {
        return marginService.profitabilityReport(viewMode, storeId, origin);
    }

    @GetMapping("/threshold-policies")
    @PreAuthorize("hasAuthority('MARGIN_VIEW')")
    public List<MarginThresholdPolicyDto> listPolicies() {
        return policyService.listPolicies();
    }

    @PostMapping("/threshold-policies")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MARGIN_POLICY_MANAGE')")
    public MarginThresholdPolicyDto createPolicy(@Valid @RequestBody CreateMarginPolicyRequest req,
                                                 @AuthenticationPrincipal SmsUserPrincipal principal) {
        return policyService.createPolicy(req, principal.employeeId());
    }

    @PostMapping("/threshold-policies/{id}/submit")
    @PreAuthorize("hasAuthority('MARGIN_POLICY_MANAGE')")
    public MarginThresholdPolicyDto submitPolicy(@PathVariable UUID id) {
        return policyService.submitPolicy(id);
    }

    @PostMapping("/threshold-policies/{id}/approve")
    @PreAuthorize("hasAuthority('COST_APPROVE')")
    public MarginThresholdPolicyDto approvePolicy(@PathVariable UUID id,
                                                  @RequestBody DecisionRequest req,
                                                  @AuthenticationPrincipal SmsUserPrincipal principal) {
        return policyService.approvePolicy(id, req.approve(), principal.employeeId());
    }
}
