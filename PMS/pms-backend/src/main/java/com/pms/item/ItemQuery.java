package com.pms.item;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The item module's public API for other modules. They never touch item tables or repositories. */
public interface ItemQuery {

    record ReorderTarget(UUID factoryId, UUID itemId, String itemCode, String itemName, String baseUom,
                         BigDecimal reorderPoint, BigDecimal safetyStock) { }

    record CategoryInfo(UUID id, String code, String name, boolean active) { }

    Optional<ItemInfo> find(UUID itemId);

    Optional<CategoryInfo> findCategory(UUID categoryId);

    /** True when the item master is ACTIVE and the item is activated (active) in that factory. */
    boolean isActiveInFactory(UUID itemId, UUID factoryId);

    /** Active item-factory configurations that specify a reorder point threshold. */
    List<ReorderTarget> activeReorderTargets();
}
