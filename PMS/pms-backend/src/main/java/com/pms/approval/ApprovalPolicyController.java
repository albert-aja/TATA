package com.pms.approval;

import com.pms.approval.ApprovalDtos.ApprovalPolicyRequest;
import com.pms.approval.ApprovalDtos.ApprovalPolicyResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/approval-policies")
class ApprovalPolicyController {

    private final ApprovalPolicyService policies;

    ApprovalPolicyController(ApprovalPolicyService policies) {
        this.policies = policies;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('APPROVAL_VIEW')")
    List<ApprovalPolicyResponse> list(@RequestParam(required = false) String docType,
                                      @RequestParam(required = false) String status) {
        return policies.list(docType, status);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('APPROVAL_VIEW')")
    ApprovalPolicyResponse get(@PathVariable UUID id) {
        return policies.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('APPROVAL_POLICY_MANAGE')")
    ApprovalPolicyResponse create(@Valid @RequestBody ApprovalPolicyRequest req) {
        return policies.create(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('APPROVAL_POLICY_MANAGE')")
    ApprovalPolicyResponse update(@PathVariable UUID id, @Valid @RequestBody ApprovalPolicyRequest req) {
        return policies.update(id, req);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('APPROVAL_POLICY_MANAGE')")
    ApprovalPolicyResponse activate(@PathVariable UUID id) {
        return policies.activate(id);
    }

    @PostMapping("/{id}/retire")
    @PreAuthorize("hasAuthority('APPROVAL_POLICY_MANAGE')")
    ApprovalPolicyResponse retire(@PathVariable UUID id) {
        return policies.retire(id);
    }
}
