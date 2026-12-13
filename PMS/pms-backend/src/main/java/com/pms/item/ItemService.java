package com.pms.item;

import com.pms.platform.audit.AuditService;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional
class ItemService {

    private final ItemRepository items;
    private final UomRepository uoms;
    private final CategoryRepository categories;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final JsonMapper json;
    private final ObjectProvider<ItemUsageChecker> usageCheckers;

    ItemService(ItemRepository items, UomRepository uoms, CategoryRepository categories, ScopeGuard scope, AuditService audit, JsonMapper json,
                ObjectProvider<ItemUsageChecker> usageCheckers) {
        this.items = items;
        this.uoms = uoms;
        this.categories = categories;
        this.scope = scope;
        this.audit = audit;
        this.json = json;
        this.usageCheckers = usageCheckers;
    }

    @Transactional(readOnly = true)
    List<ItemResponse> list(String kind, String q, String status) {
        ItemKind kindFilter = kind == null || kind.isBlank() ? null : parseKind(kind);
        ItemStatus statusFilter = status == null || status.isBlank() ? null : parseStatus(status);
        Specification<Item> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (kindFilter != null) p.add(cb.equal(root.get("kind"), kindFilter));
            if (statusFilter != null) p.add(cb.equal(root.get("status"), statusFilter));
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("code")), like), cb.like(cb.lower(root.get("name")), like)));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
        return items.findAll(spec, Sort.by("code")).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    ItemResponse get(UUID id) {
        return toResponse(find(id));
    }

    ItemResponse create(ItemRequest req) {
        requireOrgWideManage();
        String code = req.code().toUpperCase(Locale.ROOT);
        if (items.existsByCodeIgnoreCase(code)) {
            throw new ConflictException("Item code already exists: " + code);
        }
        ItemKind kind = parseKind(req.kind());
        String baseUom = req.baseUom().toUpperCase(Locale.ROOT);
        if (!uoms.existsById(baseUom)) {
            throw new NotFoundException("Unit not found: " + baseUom);
        }
        CostGranularity granularity = parseGranularity(req.costGranularity(), CostGranularity.LOT);
        validateShared(req.categoryId(), req.isLotTracked(), req.isSerialTracked(), req.shelfLifeDays(), req.gtin(), granularity);
        Item item = new Item();
        item.setCode(code);
        item.setKind(kind);
        item.setBaseUom(baseUom);
        apply(item, req.name(), req.categoryId(), req.isLotTracked(), req.isSerialTracked(), req.lotPolicy(), req.serialPolicy(),
                req.shelfLifeDays(), req.gtin(), req.isPurchased(), req.isManufactured(), req.isSoldExternally(), granularity, req.attributes(), false);
        item = items.saveAndFlush(item);
        audit.record("ITEM_CREATED", "item", item.getId(), null, null, toResponse(item));
        return toResponse(item);
    }

    ItemResponse update(UUID id, ItemUpdateRequest req) {
        requireOrgWideManage();
        Item item = find(id);
        if (!req.version().equals(item.getVersion())) {
            throw new ConflictException("The item was changed by someone else; reload and try again");
        }
        CostGranularity granularity = parseGranularity(req.costGranularity(), CostGranularity.LOT);
        validateShared(req.categoryId(), req.isLotTracked(), req.isSerialTracked(), req.shelfLifeDays(), req.gtin(), granularity);
        boolean trackingChanged = req.isLotTracked() != item.isLotTracked() || req.isSerialTracked() != item.isSerialTracked();
        if (trackingChanged && usageCheckers.orderedStream().anyMatch(c -> c.isUsed(id))) {
            throw new BusinessRuleException("Tracking cannot change after stock movements exist for this item");
        }
        ItemResponse before = toResponse(item);
        apply(item, req.name(), req.categoryId(), req.isLotTracked(), req.isSerialTracked(), req.lotPolicy(), req.serialPolicy(),
                req.shelfLifeDays(), req.gtin(), req.isPurchased(), req.isManufactured(), req.isSoldExternally(), granularity, req.attributes(), true);
        item = items.saveAndFlush(item);
        audit.record("ITEM_UPDATED", "item", item.getId(), null, before, toResponse(item));
        return toResponse(item);
    }

    ItemResponse setActive(UUID id, boolean active) {
        requireOrgWideManage();
        Item item = find(id);
        ItemStatus target = active ? ItemStatus.ACTIVE : ItemStatus.INACTIVE;
        if (item.getStatus() != target) {
            item.setStatus(target);
            item = items.saveAndFlush(item);
            audit.record(active ? "ITEM_ACTIVATED" : "ITEM_DEACTIVATED", "item", item.getId(), null, null, toResponse(item));
        }
        return toResponse(item);
    }

    // ------------------------------------------------------------ helpers
    private void validateShared(UUID categoryId, boolean lotTracked, boolean serialTracked, Integer shelfLifeDays,
                                String gtin, CostGranularity granularity) {
        if (categoryId != null && !categories.existsById(categoryId)) {
            throw new NotFoundException("Category not found");
        }
        if (shelfLifeDays != null && !lotTracked) {
            throw new BusinessRuleException("Shelf life needs lot tracking (expiry is kept per lot)");
        }
        if (granularity == CostGranularity.UNIT && !serialTracked) {
            throw new BusinessRuleException("Unit-level cost granularity requires serial tracking");
        }
        if (gtin != null && !gtin.isBlank() && !Gtin.isValid(gtin)) {
            throw new BusinessRuleException("Invalid GTIN (length or check digit)");
        }
    }

    private void apply(Item item, String name, UUID categoryId, boolean lot, boolean serial, Map<String, Object> lotPolicy,
                       Map<String, Object> serialPolicy, Integer shelfLife, String gtin, boolean purchased, boolean manufactured,
                       boolean sold, CostGranularity granularity, Map<String, Object> attributes, boolean updating) {
        item.setName(name);
        item.setCategoryId(categoryId);
        item.setLotTracked(lot);
        item.setSerialTracked(serial);
        // On update an absent (null) policy/attributes map means "unchanged"; an empty map clears it.
        if (!updating || lotPolicy != null) item.setLotPolicy(lotPolicy == null || lotPolicy.isEmpty() ? null : json.writeValueAsString(lotPolicy));
        if (!updating || serialPolicy != null) item.setSerialPolicy(serialPolicy == null || serialPolicy.isEmpty() ? null : json.writeValueAsString(serialPolicy));
        item.setShelfLifeDays(shelfLife);
        item.setGtin(gtin == null || gtin.isBlank() ? null : gtin);
        item.setPurchased(purchased);
        item.setManufactured(manufactured);
        item.setSoldExternally(sold);
        item.setCostGranularity(granularity);
        if (!updating || attributes != null) item.setAttributes(json.writeValueAsString(attributes == null ? Map.of() : attributes));
    }

    private Item find(UUID id) {
        return items.findById(id).orElseThrow(() -> new NotFoundException("Item not found"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> read(String s) {
        return s == null ? null : json.readValue(s, Map.class);
    }

    private ItemResponse toResponse(Item i) {
        return new ItemResponse(i.getId(), i.getCode(), i.getName(), i.getKind(), i.getCategoryId(), i.getBaseUom(), i.isLotTracked(),
                i.isSerialTracked(), read(i.getLotPolicy()), read(i.getSerialPolicy()), i.getShelfLifeDays(), i.getGtin(), i.isPurchased(),
                i.isManufactured(), i.isSoldExternally(), i.getCostGranularity(), i.getStatus(), read(i.getAttributes()), i.getVersion());
    }

    private static CostGranularity parseGranularity(String raw, CostGranularity fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback == null ? CostGranularity.LOT : fallback;
        }
        try {
            return CostGranularity.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown cost granularity: " + raw);
        }
    }

    private static ItemKind parseKind(String s) {
        try {
            return ItemKind.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Invalid item kind: " + s);
        }
    }

    private static ItemStatus parseStatus(String s) {
        try {
            return ItemStatus.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Invalid status: " + s);
        }
    }

    private void requireOrgWideManage() {
        if (!scope.orgWide("ITEM_MANAGE")) {
            throw new AccessDeniedException("Organization-wide ITEM_MANAGE required");
        }
    }
}
