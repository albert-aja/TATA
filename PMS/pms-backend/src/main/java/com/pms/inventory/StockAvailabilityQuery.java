package com.pms.inventory;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Read-only stock availability lookup by item and inventory class for production planning. */
public interface StockAvailabilityQuery {

    record ItemAvailability(UUID itemId, BigDecimal onHandBase, BigDecimal reservedBase, BigDecimal availableBase) { }

    Map<UUID, ItemAvailability> factoryAvailability(UUID factoryId, Collection<UUID> itemIds, Set<InventoryClass> classes);
}
