package com.pms.qc;

import com.pms.qc.QcDtos.QcPage;
import com.pms.qc.QcPhase4bDtos.NcrCloseRequest;
import com.pms.qc.QcPhase4bDtos.NcrCreateRequest;
import com.pms.qc.QcPhase4bDtos.NcrDecisionRequest;
import com.pms.qc.QcPhase4bDtos.NcrDetail;
import com.pms.qc.QcPhase4bDtos.NcrReasonRequest;
import com.pms.qc.QcPhase4bDtos.NcrSummary;
import com.pms.qc.QcPhase4bDtos.NcrUpdateRequest;
import com.pms.qc.QcPhase4bDtos.ReworkCancelRequest;
import com.pms.qc.QcPhase4bDtos.ReworkCompleteRequest;
import com.pms.qc.QcPhase4bDtos.ReworkResponse;
import com.pms.qc.QcPhase4bDtos.ReworkStartRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/qc")
class NcrController {

    private final NcrService service;

    NcrController(NcrService service) {
        this.service = service;
    }

    @GetMapping("/ncrs")
    @PreAuthorize("hasAuthority('QC_VIEW')")
    ResponseEntity<List<NcrSummary>> listNcrs(@RequestParam(required = false) UUID factoryId,
                                              @RequestParam(required = false) String status,
                                              @RequestParam(required = false) String disposition,
                                              @RequestParam(required = false) UUID inspectionId,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "50") int size) {
        QcPage<NcrSummary> res = service.listNcrs(factoryId, status, disposition, inspectionId, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @GetMapping("/ncrs/{id}")
    @PreAuthorize("hasAuthority('QC_VIEW')")
    NcrDetail getNcr(@PathVariable UUID id) {
        return service.getNcr(id);
    }

    @PostMapping("/ncrs")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QC_NCR_MANAGE')")
    NcrDetail createNcr(@Valid @RequestBody NcrCreateRequest req,
                        @RequestHeader(value = "Idempotency-Key", required = false) UUID commandId) {
        return service.create(req, commandId);
    }

    @PutMapping("/ncrs/{id}")
    @PreAuthorize("hasAuthority('QC_NCR_MANAGE')")
    NcrDetail updateNcr(@PathVariable UUID id, @Valid @RequestBody NcrUpdateRequest req) {
        return service.update(id, req);
    }

    @PostMapping("/ncrs/{id}/submit")
    @PreAuthorize("hasAuthority('QC_NCR_MANAGE')")
    NcrDetail submitNcr(@PathVariable UUID id) {
        return service.submit(id);
    }

    @PostMapping("/ncrs/{id}/approve")
    @PreAuthorize("hasAuthority('QC_NCR_APPROVE')")
    NcrDetail approveNcr(@PathVariable UUID id, @RequestBody(required = false) NcrDecisionRequest req) {
        return service.approve(id, req);
    }

    @PostMapping("/ncrs/{id}/reject")
    @PreAuthorize("hasAuthority('QC_NCR_APPROVE')")
    NcrDetail rejectNcr(@PathVariable UUID id, @Valid @RequestBody NcrReasonRequest req) {
        return service.reject(id, req);
    }

    @PostMapping("/ncrs/{id}/close")
    @PreAuthorize("hasAuthority('QC_NCR_MANAGE')")
    NcrDetail closeNcr(@PathVariable UUID id, @RequestBody(required = false) NcrCloseRequest req) {
        return service.close(id, req);
    }

    @PostMapping("/ncrs/{id}/cancel")
    @PreAuthorize("hasAuthority('QC_NCR_MANAGE')")
    NcrDetail cancelNcr(@PathVariable UUID id, @Valid @RequestBody NcrReasonRequest req) {
        return service.cancel(id, req);
    }

    // ------------------------------------------------------------ Rework Requests
    @GetMapping("/reworks")
    @PreAuthorize("hasAuthority('QC_VIEW')")
    ResponseEntity<List<ReworkResponse>> listReworks(@RequestParam(required = false) UUID factoryId,
                                                     @RequestParam(required = false) String status,
                                                     @RequestParam(required = false) UUID ncrId,
                                                     @RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "50") int size) {
        QcPage<ReworkResponse> res = service.listReworks(factoryId, status, ncrId, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @PostMapping("/reworks/{id}/start")
    @PreAuthorize("hasAuthority('QC_NCR_MANAGE')")
    ReworkResponse startRework(@PathVariable UUID id, @RequestBody(required = false) ReworkStartRequest req) {
        return service.startRework(id, req);
    }

    @PostMapping("/reworks/{id}/complete")
    @PreAuthorize("hasAuthority('QC_NCR_MANAGE')")
    ReworkResponse completeRework(@PathVariable UUID id, @RequestBody(required = false) ReworkCompleteRequest req) {
        return service.completeRework(id, req);
    }

    @PostMapping("/reworks/{id}/cancel")
    @PreAuthorize("hasAuthority('QC_NCR_MANAGE')")
    ReworkResponse cancelRework(@PathVariable UUID id, @Valid @RequestBody ReworkCancelRequest req) {
        return service.cancelRework(id, req);
    }
}
