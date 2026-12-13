package com.pms.qc;

import com.pms.qc.QcDtos.QcPage;
import com.pms.qc.QcPhase4bDtos.RecallCloseRequest;
import com.pms.qc.QcPhase4bDtos.RecallCreateRequest;
import com.pms.qc.QcPhase4bDtos.RecallDetail;
import com.pms.qc.QcPhase4bDtos.RecallFindingUpdateRequest;
import com.pms.qc.QcPhase4bDtos.RecallQuarantineRequest;
import com.pms.qc.QcPhase4bDtos.RecallSubjectInput;
import com.pms.qc.QcPhase4bDtos.RecallSummary;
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
@RequestMapping("/api/v1/qc/recalls")
class RecallController {

    private final RecallService service;

    RecallController(RecallService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('QC_VIEW')")
    ResponseEntity<List<RecallSummary>> list(@RequestParam(required = false) UUID factoryId,
                                           @RequestParam(required = false) String status,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "50") int size) {
        QcPage<RecallSummary> res = service.list(factoryId, status, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('QC_VIEW')")
    RecallDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QC_RECALL_MANAGE')")
    RecallDetail create(@Valid @RequestBody RecallCreateRequest req,
                        @RequestHeader(value = "Idempotency-Key", required = false) UUID commandId) {
        return service.create(req, commandId);
    }

    @PostMapping("/{id}/subjects")
    @PreAuthorize("hasAuthority('QC_RECALL_MANAGE')")
    RecallDetail addSubject(@PathVariable UUID id, @Valid @RequestBody RecallSubjectInput input) {
        return service.addSubject(id, input);
    }

    @PostMapping("/{id}/trace")
    @PreAuthorize("hasAuthority('QC_RECALL_MANAGE')")
    RecallDetail trace(@PathVariable UUID id) {
        return service.trace(id);
    }

    @PostMapping("/{id}/quarantine")
    @PreAuthorize("hasAuthority('QC_RECALL_MANAGE')")
    RecallDetail quarantine(@PathVariable UUID id, @RequestBody(required = false) RecallQuarantineRequest req) {
        return service.quarantine(id, req);
    }

    @PutMapping("/{id}/findings/{findingId}")
    @PreAuthorize("hasAuthority('QC_RECALL_MANAGE')")
    RecallDetail updateFinding(@PathVariable UUID id, @PathVariable UUID findingId,
                               @Valid @RequestBody RecallFindingUpdateRequest req) {
        return service.updateFinding(id, findingId, req);
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority('QC_RECALL_MANAGE')")
    RecallDetail close(@PathVariable UUID id, @Valid @RequestBody RecallCloseRequest req) {
        return service.close(id, req);
    }
}
