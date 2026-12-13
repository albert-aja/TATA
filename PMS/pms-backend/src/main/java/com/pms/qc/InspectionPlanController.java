package com.pms.qc;

import com.pms.qc.QcDtos.InspectionPlanCreateRequest;
import com.pms.qc.QcDtos.InspectionPlanDetail;
import com.pms.qc.QcDtos.InspectionPlanSummary;
import com.pms.qc.QcDtos.InspectionPlanUpdateRequest;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/qc/plans")
class InspectionPlanController {

    private final InspectionPlanService service;

    InspectionPlanController(InspectionPlanService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('QC_VIEW')")
    ResponseEntity<List<InspectionPlanSummary>> list(@RequestParam(required = false) String appliesTo,
                                                     @RequestParam(required = false) String status,
                                                     @RequestParam(required = false) UUID itemId,
                                                     @RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "50") int size) {
        QcPage<InspectionPlanSummary> res = service.list(appliesTo, status, itemId, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('QC_VIEW')")
    InspectionPlanDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QC_PLAN_MANAGE')")
    InspectionPlanDetail create(@Valid @RequestBody InspectionPlanCreateRequest req) {
        return service.create(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('QC_PLAN_MANAGE')")
    InspectionPlanDetail update(@PathVariable UUID id, @Valid @RequestBody InspectionPlanUpdateRequest req) {
        return service.update(id, req);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('QC_PLAN_MANAGE')")
    InspectionPlanDetail activate(@PathVariable UUID id) {
        return service.activate(id);
    }

    @PostMapping("/{id}/archive")
    @PreAuthorize("hasAuthority('QC_PLAN_MANAGE')")
    InspectionPlanDetail archive(@PathVariable UUID id) {
        return service.archive(id);
    }

    @PostMapping("/{id}/new-version")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QC_PLAN_MANAGE')")
    InspectionPlanDetail newVersion(@PathVariable UUID id) {
        return service.newVersion(id);
    }
}
