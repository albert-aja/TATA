package com.pms.approval;

import com.pms.approval.ApprovalDtos.ApprovalDecisionRequest;
import com.pms.approval.ApprovalDtos.ApprovalRejectRequest;
import com.pms.approval.ApprovalDtos.ApprovalRequestResponse;
import com.pms.approval.ApprovalDtos.ApprovalRequestSummary;
import com.pms.platform.web.Pagination;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/approvals")
class ApprovalController {

    private final ApprovalService approvals;

    ApprovalController(ApprovalService approvals) {
        this.approvals = approvals;
    }

    @GetMapping("/inbox")
    @PreAuthorize("hasAuthority('APPROVAL_VIEW')")
    ResponseEntity<List<ApprovalRequestSummary>> inbox(@RequestParam(required = false) String docType,
                                                       @RequestParam(required = false) UUID factoryId,
                                                       @RequestParam(defaultValue = "0") int page,
                                                       @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(approvals.inbox(docType, factoryId, 1000), page, size);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('APPROVAL_VIEW')")
    ResponseEntity<List<ApprovalRequestSummary>> list(@RequestParam(required = false) String docType,
                                                      @RequestParam(required = false) UUID docId,
                                                      @RequestParam(required = false) String status,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(approvals.list(docType, docId, status, 1000), page, size);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('APPROVAL_VIEW')")
    ApprovalRequestResponse get(@PathVariable UUID id) {
        return approvals.get(id);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("isAuthenticated()")
    ApprovalRequestResponse approve(@PathVariable UUID id,
                                    @RequestHeader("Idempotency-Key") UUID key,
                                    @Valid @RequestBody(required = false) ApprovalDecisionRequest req) {
        return approvals.approve(id, req == null ? null : req.note(), req == null ? null : req.via(), key);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("isAuthenticated()")
    ApprovalRequestResponse reject(@PathVariable UUID id,
                                   @RequestHeader("Idempotency-Key") UUID key,
                                   @Valid @RequestBody ApprovalRejectRequest req) {
        return approvals.reject(id, req.reason(), req.via(), key);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("isAuthenticated()")
    ApprovalRequestResponse cancel(@PathVariable UUID id,
                                   @Valid @RequestBody(required = false) ApprovalDecisionRequest req) {
        return approvals.cancel(id, req == null ? null : req.note());
    }
}
