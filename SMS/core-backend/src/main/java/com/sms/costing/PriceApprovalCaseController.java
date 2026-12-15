package com.sms.costing;

import com.sms.common.security.SmsUserPrincipal;
import com.sms.costing.CostingDtos.DecidePriceApprovalCaseRequest;
import com.sms.costing.CostingDtos.OpenPriceApprovalCaseRequest;
import com.sms.costing.CostingDtos.OverridePriceApprovalCaseRequest;
import com.sms.costing.CostingDtos.PriceApprovalCaseResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Backend-owned price approval cases with field-level MARGIN_VIEW redaction and MARGIN_OVERRIDE gates. */
@RestController
@RequestMapping("/api/price-approval-cases")
@RequiredArgsConstructor
public class PriceApprovalCaseController {

    private final PriceApprovalCaseService service;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyAuthority('SALES_ORDER_MANAGE', 'MARGIN_VIEW')")
    public PriceApprovalCaseResponse openCase(@Valid @RequestBody OpenPriceApprovalCaseRequest req,
                                              @AuthenticationPrincipal SmsUserPrincipal principal,
                                              Authentication authentication) {
        PriceApprovalCaseResponse resp = service.openCase(req, principal.employeeId());
        return hasAuthority(authentication, "MARGIN_VIEW") ? resp : resp.redacted();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('SALES_ORDER_MANAGE', 'MARGIN_VIEW')")
    public PriceApprovalCaseResponse getCase(@PathVariable UUID id, Authentication authentication) {
        return service.getCase(id, hasAuthority(authentication, "MARGIN_VIEW"));
    }

    @PostMapping("/{id}/decide")
    @PreAuthorize("isAuthenticated()")
    public PriceApprovalCaseResponse decide(@PathVariable UUID id,
                                            @Valid @RequestBody DecidePriceApprovalCaseRequest req,
                                            @AuthenticationPrincipal SmsUserPrincipal principal,
                                            Authentication authentication) {
        PriceApprovalCaseResponse resp = service.decide(
                id,
                req.stepOrder(),
                principal.employeeId(),
                principal.roles(),
                hasAuthority(authentication, "MARGIN_OVERRIDE"),
                req.approve(),
                req.comment());
        return hasAuthority(authentication, "MARGIN_VIEW") ? resp : resp.redacted();
    }

    @PostMapping("/{id}/revalidate")
    @PreAuthorize("hasAnyAuthority('MARGIN_VIEW', 'SALES_ORDER_MANAGE')")
    public PriceApprovalCaseResponse revalidate(@PathVariable UUID id,
                                                @AuthenticationPrincipal SmsUserPrincipal principal,
                                                Authentication authentication) {
        PriceApprovalCaseResponse resp = service.revalidate(id, principal != null ? principal.employeeId() : null);
        return hasAuthority(authentication, "MARGIN_VIEW") ? resp : resp.redacted();
    }

    @PostMapping("/{id}/override")
    @PreAuthorize("hasAuthority('MARGIN_OVERRIDE')")
    public PriceApprovalCaseResponse override(@PathVariable UUID id,
                                              @Valid @RequestBody OverridePriceApprovalCaseRequest req,
                                              @AuthenticationPrincipal SmsUserPrincipal principal,
                                              Authentication authentication) {
        PriceApprovalCaseResponse resp = service.overrideCase(id, principal.employeeId(), req.reason());
        return hasAuthority(authentication, "MARGIN_VIEW") ? resp : resp.redacted();
    }

    private static boolean hasAuthority(Authentication auth, String authority) {
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> authority.equals(a.getAuthority()));
    }
}
