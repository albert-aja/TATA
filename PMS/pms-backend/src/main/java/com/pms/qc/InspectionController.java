package com.pms.qc;

import com.pms.qc.QcDtos.DefectCreateRequest;
import com.pms.qc.QcDtos.InspectionCompleteRequest;
import com.pms.qc.QcDtos.InspectionCreateRequest;
import com.pms.qc.QcDtos.InspectionDetail;
import com.pms.qc.QcDtos.InspectionResultsUpsertRequest;
import com.pms.qc.QcDtos.InspectionSummary;
import com.pms.qc.QcDtos.QcPage;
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
@RequestMapping("/api/v1/qc/inspections")
class InspectionController {

    private final InspectionService service;

    InspectionController(InspectionService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('QC_VIEW')")
    ResponseEntity<List<InspectionSummary>> list(@RequestParam(required = false) UUID factoryId,
                                                 @RequestParam(required = false) String type,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(required = false) UUID lotId,
                                                 @RequestParam(required = false) String subjectType,
                                                 @RequestParam(required = false) UUID subjectId,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "50") int size) {
        QcPage<InspectionSummary> res = service.list(factoryId, type, status, lotId, subjectType, subjectId, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('QC_VIEW')")
    InspectionDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QC_INSPECT')")
    InspectionDetail create(@Valid @RequestBody InspectionCreateRequest req,
                            @RequestHeader(value = "Idempotency-Key", required = false) UUID commandId) {
        return service.create(req, commandId);
    }

    @PutMapping("/{id}/results")
    @PreAuthorize("hasAuthority('QC_INSPECT')")
    InspectionDetail upsertResults(@PathVariable UUID id, @Valid @RequestBody InspectionResultsUpsertRequest req) {
        return service.upsertResults(id, req);
    }

    @PostMapping("/{id}/defects")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QC_INSPECT')")
    InspectionDetail addDefect(@PathVariable UUID id,
                               @Valid @RequestBody DefectCreateRequest req,
                               @RequestHeader(value = "Idempotency-Key", required = false) UUID commandId) {
        return service.addDefect(id, req, commandId);
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAuthority('QC_INSPECT')")
    InspectionDetail complete(@PathVariable UUID id,
                              @Valid @RequestBody InspectionCompleteRequest req,
                              @RequestHeader("Idempotency-Key") UUID commandId) {
        return service.complete(id, req, commandId);
    }
}
