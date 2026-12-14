package com.pms.platform.ops;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/ops")
class OpsHealthController {

    private final OpsHealthService service;

    OpsHealthController(OpsHealthService service) {
        this.service = service;
    }

    @GetMapping("/health-summary")
    @PreAuthorize("hasAuthority('OPS_VIEW')")
    OpsHealthSummaryResponse healthSummary() {
        return service.summary();
    }
}
