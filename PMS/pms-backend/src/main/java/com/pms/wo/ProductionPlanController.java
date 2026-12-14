package com.pms.wo;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ProductionPlanController {

    private final ProductionPlanService service;

    ProductionPlanController(ProductionPlanService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/production-plans")
    @PreAuthorize("hasAuthority('PLAN_VIEW')")
    ResponseEntity<List<ProductionPlanSummary>> list(
            @RequestParam(required = false) UUID factoryId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        ProductionPlanService.PlanPage res = service.list(factoryId, status, from, to, page, size);
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(res.totalCount()))
                .body(res.items());
    }

    @GetMapping("/api/v1/production-plans/{id}")
    @PreAuthorize("hasAuthority('PLAN_VIEW')")
    ProductionPlanResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping("/api/v1/production-plans/{id}/readiness")
    @PreAuthorize("hasAuthority('PLAN_VIEW')")
    PlanReadinessResponse readiness(@PathVariable UUID id) {
        return service.readiness(id);
    }

    @PostMapping("/api/v1/production-plans")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PLAN_MANAGE')")
    ProductionPlanResponse create(@Valid @RequestBody ProductionPlanRequest req) {
        return service.create(req);
    }

    @PutMapping("/api/v1/production-plans/{id}")
    @PreAuthorize("hasAuthority('PLAN_MANAGE')")
    ProductionPlanResponse update(@PathVariable UUID id, @Valid @RequestBody ProductionPlanRequest req) {
        return service.update(id, req);
    }

    @PostMapping("/api/v1/production-plans/{id}/confirm")
    @PreAuthorize("hasAuthority('PLAN_MANAGE')")
    ProductionPlanResponse confirm(@PathVariable UUID id) {
        return service.confirm(id);
    }

    @PostMapping("/api/v1/production-plans/{id}/generate-work-orders")
    @PreAuthorize("hasAuthority('PLAN_MANAGE') and hasAuthority('WO_MANAGE')")
    GenerateWorkOrdersResponse generateWorkOrders(
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) GenerateWorkOrdersRequest req) {
        return service.generateWorkOrders(id, req);
    }

    @PostMapping("/api/v1/production-plans/{id}/close")
    @PreAuthorize("hasAuthority('PLAN_MANAGE')")
    ProductionPlanResponse close(@PathVariable UUID id) {
        return service.close(id);
    }

    @PostMapping("/api/v1/production-plans/{id}/cancel")
    @PreAuthorize("hasAuthority('PLAN_MANAGE')")
    ProductionPlanResponse cancel(@PathVariable UUID id, @Valid @RequestBody PlanCancelRequest req) {
        return service.cancel(id, req.reason());
    }

    @GetMapping("/api/v1/planning/schedule")
    @PreAuthorize("hasAuthority('PLAN_VIEW')")
    ScheduleViewResponse schedule(
            @RequestParam UUID factoryId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID workstationId) {
        return service.schedule(factoryId, from, to, workstationId);
    }

    @PostMapping("/api/v1/planning/work-orders/{id}/reschedule")
    @PreAuthorize("hasAuthority('PLAN_MANAGE') or hasAuthority('WO_MANAGE')")
    WorkOrderResponse rescheduleWorkOrder(
            @PathVariable UUID id,
            @Valid @RequestBody RescheduleWorkOrderRequest req) {
        return service.rescheduleWorkOrder(id, req);
    }
}
