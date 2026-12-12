package com.pms.procurement;

import com.pms.platform.audit.AuditService;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class SupplierService implements SupplierQuery {

    private final SupplierRepository suppliers;
    private final ScopeGuard scope;
    private final AuditService audit;

    SupplierService(SupplierRepository suppliers, ScopeGuard scope, AuditService audit) {
        this.suppliers = suppliers;
        this.scope = scope;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    List<SupplierResponse> list(Boolean active) {
        List<Supplier> all = active == null ? suppliers.findAll() : suppliers.findAllByActive(active);
        return all.stream().sorted(Comparator.comparing(s -> s.getCode().toUpperCase())).map(SupplierResponse::of).toList();
    }

    @Transactional(readOnly = true)
    SupplierResponse get(UUID id) {
        return SupplierResponse.of(load(id));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SupplierInfo> find(UUID id) {
        return suppliers.findById(id).map(s -> new SupplierInfo(s.getId(), s.getCode(), s.getName(), s.isActive()));
    }

    SupplierResponse create(SupplierRequest req) {
        requireOrgWideManage();
        String code = req.code().toUpperCase();
        if (suppliers.existsByCodeIgnoreCase(code)) {
            throw new ConflictException("Supplier code already exists: " + code);
        }
        Supplier s = new Supplier();
        s.setCode(code);
        s.setName(req.name().trim());
        s.setContact(blankToNull(req.contact()));
        s.setPaymentTerms(blankToNull(req.paymentTerms()));
        s = suppliers.saveAndFlush(s);
        audit.record("SUPPLIER_CREATED", "supplier", s.getId(), null, null, SupplierResponse.of(s));
        return SupplierResponse.of(s);
    }

    SupplierResponse update(UUID id, SupplierUpdateRequest req) {
        requireOrgWideManage();
        Supplier s = load(id);
        if (!req.version().equals(s.getVersion())) {
            throw new ConflictException("The supplier was changed by someone else; reload and try again");
        }
        SupplierResponse before = SupplierResponse.of(s);
        s.setName(req.name().trim());
        s.setContact(blankToNull(req.contact()));
        s.setPaymentTerms(blankToNull(req.paymentTerms()));
        s = suppliers.saveAndFlush(s);
        audit.record("SUPPLIER_UPDATED", "supplier", id, null, before, SupplierResponse.of(s));
        return SupplierResponse.of(s);
    }

    SupplierResponse setActive(UUID id, boolean active) {
        requireOrgWideManage();
        Supplier s = load(id);
        SupplierResponse before = SupplierResponse.of(s);
        s.setActive(active);
        s = suppliers.saveAndFlush(s);
        audit.record(active ? "SUPPLIER_ACTIVATED" : "SUPPLIER_DEACTIVATED", "supplier", id, null, before, SupplierResponse.of(s));
        return SupplierResponse.of(s);
    }

    private Supplier load(UUID id) {
        return suppliers.findById(id).orElseThrow(() -> new NotFoundException("Supplier not found"));
    }

    private void requireOrgWideManage() {
        if (!scope.orgWide("PROC_MANAGE")) {
            throw new AccessDeniedException("Organization-wide PROC_MANAGE required");
        }
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
