package com.pms.wo;

import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Shop-floor Station mode endpoint anchored to a single workstation. */
@RestController
@RequestMapping("/api/v1/workstations")
class StationController {

    private final StationService service;

    StationController(StationService service) {
        this.service = service;
    }

    @GetMapping("/{workstationId}/station")
    @PreAuthorize("hasAnyAuthority('WO_VIEW','DOWNTIME_VIEW')")
    StationResponse station(@PathVariable UUID workstationId) {
        return service.station(workstationId);
    }
}
