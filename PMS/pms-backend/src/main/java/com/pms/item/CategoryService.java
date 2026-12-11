package com.pms.item;

import com.pms.platform.audit.AuditService;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class CategoryService {

    private final CategoryRepository categories;
    private final ScopeGuard scope;
    private final AuditService audit;

    CategoryService(CategoryRepository categories, ScopeGuard scope, AuditService audit) {
        this.categories = categories;
        this.scope = scope;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    List<CategoryResponse> list() {
        return categories.findAll().stream().sorted(java.util.Comparator.comparing(c -> c.getCode().toUpperCase())).map(CategoryResponse::of).toList();
    }

    CategoryResponse create(CategoryRequest req) {
        requireOrgWideManage();
        String code = req.code().toUpperCase();
        if (categories.existsByCodeIgnoreCase(code)) {
            throw new ConflictException("Category code already exists: " + code);
        }
        if (req.parentId() != null && !categories.existsById(req.parentId())) {
            throw new NotFoundException("Parent category not found");
        }
        Category c = new Category();
        c.setCode(code);
        c.setName(req.name());
        c.setParentId(req.parentId());
        c = categories.saveAndFlush(c);
        audit.record("CATEGORY_CREATED", "item_category", c.getId(), null, null, CategoryResponse.of(c));
        return CategoryResponse.of(c);
    }

    CategoryResponse update(UUID id, CategoryUpdateRequest req) {
        requireOrgWideManage();
        Category c = categories.findById(id).orElseThrow(() -> new NotFoundException("Category not found"));
        if (!req.version().equals(c.getVersion())) {
            throw new ConflictException("The category was changed by someone else; reload and try again");
        }
        if (req.parentId() != null) {
            if (!categories.existsById(req.parentId())) {
                throw new NotFoundException("Parent category not found");
            }
            if (createsCycle(id, req.parentId())) {
                throw new BusinessRuleException("A category cannot be placed under itself or one of its descendants");
            }
        }
        if (!req.active() && c.isActive() && categories.findAllByParentId(id).stream().anyMatch(Category::isActive)) {
            throw new BusinessRuleException("Deactivate or move the active child categories first");
        }
        CategoryResponse before = CategoryResponse.of(c);
        c.setName(req.name());
        c.setParentId(req.parentId());
        c.setActive(req.active());
        c = categories.saveAndFlush(c);
        audit.record("CATEGORY_UPDATED", "item_category", c.getId(), null, before, CategoryResponse.of(c));
        return CategoryResponse.of(c);
    }

    /** True when placing {@code id} under {@code newParentId} would make it its own ancestor. */
    private boolean createsCycle(UUID id, UUID newParentId) {
        Set<UUID> seen = new HashSet<>();
        UUID cursor = newParentId;
        while (cursor != null && seen.add(cursor)) {
            if (cursor.equals(id)) return true;
            cursor = categories.findById(cursor).map(Category::getParentId).orElse(null);
        }
        return false;
    }

    private void requireOrgWideManage() {
        if (!scope.orgWide("ITEM_MANAGE")) {
            throw new AccessDeniedException("Organization-wide ITEM_MANAGE required");
        }
    }
}
