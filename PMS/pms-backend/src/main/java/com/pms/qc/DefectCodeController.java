package com.pms.qc;

import com.pms.qc.QcDtos.DefectCodeCreateRequest;
import com.pms.qc.QcDtos.DefectCodeResponse;
import com.pms.qc.QcDtos.DefectCodeUpdateRequest;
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
@RequestMapping("/api/v1/qc/defect-codes")
class DefectCodeController {

    private final DefectCodeService service;

    DefectCodeController(DefectCodeService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('QC_VIEW')")
    List<DefectCodeResponse> list(@RequestParam(required = false) Boolean active) {
        return service.list(active);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QC_PLAN_MANAGE')")
    DefectCodeResponse create(@Valid @RequestBody DefectCodeCreateRequest req) {
        return service.create(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('QC_PLAN_MANAGE')")
    DefectCodeResponse update(@PathVariable UUID id, @Valid @RequestBody DefectCodeUpdateRequest req) {
        return service.update(id, req);
    }
}
