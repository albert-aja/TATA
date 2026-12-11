package com.pms.item;

import com.pms.platform.audit.AuditService;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.NotFoundException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Per-factory activation. Out-of-scope factories are reported as 404; visible-but-not-managed as 403. */
@Service
@Transactional
class ItemFactoryService {

    private static final String VIEW = "ITEM_VIEW";
    private static final String MANAGE = "ITEM_MANAGE";

    private final ItemRepository items;
    private final ItemFactoryRepository itemFactories;
    private final ScopeGuard scope;
    private final ScopeCatalog catalog;
    private final AuditService audit;

    ItemFactoryService(ItemRepository items, ItemFactoryRepository itemFactories, ScopeGuard scope, ScopeCatalog catalog, AuditService audit) {
        this.items = items;
        this.itemFactories = itemFactories;
        this.scope = scope;
        this.catalog = catalog;
        this.audit = audit;
    }

    ItemFactoryResponse set(UUID factoryId, UUID itemId, ItemFactoryRequest req) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        if (!ctx.can(MANAGE, factoryId)) {
            throw new AccessDeniedException("Missing ITEM_MANAGE for this factory");
        }
        Item item = items.findById(itemId).orElseThrow(() -> new NotFoundException("Item not found"));
        if (req.defaultWarehouseId() != null
                && !catalog.factoryOfWarehouse(req.defaultWarehouseId()).map(factoryId::equals).orElse(false)) {
            throw new BusinessRuleException("The default warehouse must belong to this factory");
        }
        ItemFactory row = itemFactories.findByItemIdAndFactoryId(itemId, factoryId).orElse(null);
        boolean newlyActive = req.active() && (row == null || !row.isActive());
        if (newlyActive && item.getStatus() == ItemStatus.INACTIVE) {
            throw new BusinessRuleException("An inactive item cannot be activated in a factory");
        }
        if (row == null) {
            row = new ItemFactory();
            row.setItemId(itemId);
            row.setFactoryId(factoryId);
        }
        row.setActive(req.active());
        row.setDefaultWarehouseId(req.defaultWarehouseId());
        row.setReorderPoint(req.reorderPoint());
        row.setSafetyStock(req.safetyStock());
        row = itemFactories.saveAndFlush(row);
        audit.record("ITEM_FACTORY_SET", "item_factory", row.getId(), factoryId, null, ItemFactoryResponse.of(row));
        return ItemFactoryResponse.of(row);
    }

    @Transactional(readOnly = true)
    List<ItemFactoryListItem> listForFactory(UUID factoryId) {
        if (!scope.current().can(VIEW, factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        List<ItemFactory> rows = itemFactories.findAllByFactoryId(factoryId);
        Map<UUID, Item> byId = items.findAllById(rows.stream().map(ItemFactory::getItemId).toList()).stream()
                .collect(Collectors.toMap(Item::getId, Function.identity()));
        return rows.stream().filter(r -> byId.containsKey(r.getItemId()))
                .map(r -> {
                    Item i = byId.get(r.getItemId());
                    return new ItemFactoryListItem(i.getId(), i.getCode(), i.getName(), i.getKind(), i.getBaseUom(), i.getStatus(), r.isActive(),
                            r.getDefaultWarehouseId(), r.getReorderPoint(), r.getSafetyStock());
                })
                .sorted(Comparator.comparing(ItemFactoryListItem::code)).toList();
    }

    /** Activation rows of one item, restricted to factories the caller may see. */
    @Transactional(readOnly = true)
    List<ItemFactoryResponse> listForItem(UUID itemId) {
        if (!items.existsById(itemId)) {
            throw new NotFoundException("Item not found");
        }
        ScopeContext ctx = scope.current();
        return itemFactories.findAllByItemId(itemId).stream().filter(r -> ctx.can(VIEW, r.getFactoryId())).map(ItemFactoryResponse::of).toList();
    }
}
