package com.pms.org;

import com.pms.platform.audit.AuditService;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.scope.ScopedSpec;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Org use cases. Out-of-scope data is reported as 404 (never 403) so existence is not leaked.
 * Reads are filtered by the caller's ScopeContext in the query itself.
 */
@Service
@Transactional
class OrgService {

    private static final String VIEW = "ORG_VIEW";
    private static final String MANAGE = "ORG_MANAGE";
    private static final Set<String> WAREHOUSE_TYPES = Set.of("RAW", "WIP", "FG", "QUARANTINE", "SCRAP", "PACKAGING", "MIXED");

    private final OrganizationRepository organizations;
    private final LegalEntityRepository legalEntities;
    private final FactoryRepository factories;
    private final WarehouseRepository warehouses;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final String organizationCode;

    OrgService(OrganizationRepository organizations, LegalEntityRepository legalEntities, FactoryRepository factories,
               WarehouseRepository warehouses, ScopeGuard scope, AuditService audit,
               @Value("${pms.organization.code:ORG1}") String organizationCode) {
        this.organizations = organizations;
        this.legalEntities = legalEntities;
        this.factories = factories;
        this.warehouses = warehouses;
        this.scope = scope;
        this.audit = audit;
        this.organizationCode = organizationCode;
    }

    // ------------------------------------------------------------ legal entities
    @Transactional(readOnly = true)
    List<LegalEntityResponse> listLegalEntities() {
        ScopeContext ctx = scope.current();
        List<LegalEntity> result;
        if (ctx.isOrgWide(VIEW)) {
            result = legalEntities.findAll(Sort.by("code"));
        } else {
            Set<UUID> ids = factories.findAll(ScopedSpec.<Factory>idIn("id", ctx.factoryIds(VIEW))).stream()
                    .map(Factory::getLegalEntityId).collect(Collectors.toSet());
            result = ids.isEmpty() ? List.of() : legalEntities.findAllByIdIn(ids);
        }
        return result.stream().sorted(Comparator.comparing(LegalEntity::getCode)).map(LegalEntityResponse::of).toList();
    }

    LegalEntityResponse createLegalEntity(LegalEntityRequest req) {
        requireOrgWideManage();
        if (legalEntities.existsByCode(req.code())) {
            throw new ConflictException("Legal entity code already exists: " + req.code());
        }
        LegalEntity e = new LegalEntity();
        e.setOrganizationId(organizationId());
        e.setCode(req.code());
        e.setName(req.name());
        e.setRegistrationNo(req.registrationNo());
        e = legalEntities.saveAndFlush(e);
        audit.record("LEGAL_ENTITY_CREATED", "legal_entity", e.getId(), null, null, LegalEntityResponse.of(e));
        return LegalEntityResponse.of(e);
    }

    // ------------------------------------------------------------ factories
    @Transactional(readOnly = true)
    List<FactoryResponse> listFactories() {
        return factories.findAll(ScopedSpec.<Factory>idIn("id", scope.current().factoryIds(VIEW)), Sort.by("code"))
                .stream().map(FactoryResponse::of).toList();
    }

    @Transactional(readOnly = true)
    FactoryResponse getFactory(UUID id) {
        if (!scope.current().can(VIEW, id)) {
            throw new NotFoundException("Factory not found");
        }
        return factories.findById(id).map(FactoryResponse::of).orElseThrow(() -> new NotFoundException("Factory not found"));
    }

    FactoryResponse createFactory(FactoryRequest req) {
        requireOrgWideManage();
        if (!legalEntities.existsById(req.legalEntityId())) {
            throw new NotFoundException("Legal entity not found");
        }
        if (factories.existsByCode(req.code())) {
            throw new ConflictException("Factory code already exists: " + req.code());
        }
        Factory f = new Factory();
        f.setOrganizationId(organizationId());
        f.setLegalEntityId(req.legalEntityId());
        f.setCode(req.code());
        f.setName(req.name());
        f.setAddress(req.address());
        if (req.timezone() != null && !req.timezone().isBlank()) {
            f.setTimezone(req.timezone());
        }
        f = factories.saveAndFlush(f);
        audit.record("FACTORY_CREATED", "factory", f.getId(), f.getId(), null, FactoryResponse.of(f));
        return FactoryResponse.of(f);
    }

    // ------------------------------------------------------------ warehouses
    @Transactional(readOnly = true)
    List<WarehouseResponse> listWarehouses() {
        ScopeContext ctx = scope.current();
        Specification<Warehouse> spec = (root, q, cb) -> {
            List<Predicate> any = new ArrayList<>();
            if (!ctx.factoryIds(VIEW).isEmpty()) any.add(root.get("factoryId").in(ctx.factoryIds(VIEW)));
            if (!ctx.warehouseIds(VIEW).isEmpty()) any.add(root.get("id").in(ctx.warehouseIds(VIEW)));
            return any.isEmpty() ? cb.disjunction() : cb.or(any.toArray(Predicate[]::new));
        };
        return warehouses.findAll(spec, Sort.by("code")).stream().map(WarehouseResponse::of).toList();
    }

    @Transactional(readOnly = true)
    List<WarehouseResponse> listWarehousesOfFactory(UUID factoryId) {
        ScopeContext ctx = scope.current();
        List<Warehouse> all = warehouses.findAllByFactoryId(factoryId);
        List<Warehouse> visible = ctx.can(VIEW, factoryId) ? all
                : all.stream().filter(w -> ctx.warehouseIds(VIEW).contains(w.getId())).toList();
        if (visible.isEmpty() && !ctx.can(VIEW, factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        return visible.stream().sorted(Comparator.comparing(Warehouse::getCode)).map(WarehouseResponse::of).toList();
    }

    @Transactional(readOnly = true)
    WarehouseResponse getWarehouse(UUID id) {
        Warehouse w = warehouses.findById(id).orElseThrow(() -> new NotFoundException("Warehouse not found"));
        if (!scope.current().canWarehouse(VIEW, w.getFactoryId(), w.getId())) {
            throw new NotFoundException("Warehouse not found");
        }
        return WarehouseResponse.of(w);
    }

    WarehouseResponse createWarehouse(UUID factoryId, WarehouseRequest req) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, factoryId) || !factories.existsById(factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        if (!ctx.can(MANAGE, factoryId)) {
            throw new AccessDeniedException("Missing ORG_MANAGE for this factory");
        }
        String type = req.type() == null || req.type().isBlank() ? "MIXED" : req.type();
        if (!WAREHOUSE_TYPES.contains(type)) {
            throw new BusinessRuleException("Invalid warehouse type: " + type);
        }
        if (warehouses.existsByFactoryIdAndCode(factoryId, req.code())) {
            throw new ConflictException("Warehouse code already exists in this factory: " + req.code());
        }
        Warehouse w = new Warehouse();
        w.setFactoryId(factoryId);
        w.setCode(req.code());
        w.setName(req.name());
        w.setType(type);
        w = warehouses.saveAndFlush(w);
        audit.record("WAREHOUSE_CREATED", "warehouse", w.getId(), factoryId, null, WarehouseResponse.of(w));
        return WarehouseResponse.of(w);
    }

    // ------------------------------------------------------------ helpers
    private void requireOrgWideManage() {
        if (!scope.orgWide(MANAGE)) {
            throw new AccessDeniedException("Organization-wide ORG_MANAGE required");
        }
    }

    private UUID organizationId() {
        return organizations.findByCode(organizationCode).orElseGet(() -> {
            Organization o = new Organization();
            o.setCode(organizationCode);
            o.setName("Organization");
            return organizations.saveAndFlush(o);
        }).getId();
    }
}
