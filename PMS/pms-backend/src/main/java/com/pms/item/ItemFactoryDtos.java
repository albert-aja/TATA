package com.pms.item;

import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;
import java.util.UUID;

record ItemFactoryRequest(boolean active, UUID defaultWarehouseId, @DecimalMin("0") BigDecimal reorderPoint, @DecimalMin("0") BigDecimal safetyStock) { }

record ItemFactoryResponse(UUID itemId, UUID factoryId, boolean active, UUID defaultWarehouseId, BigDecimal reorderPoint, BigDecimal safetyStock) {
    static ItemFactoryResponse of(ItemFactory f) {
        return new ItemFactoryResponse(f.getItemId(), f.getFactoryId(), f.isActive(), f.getDefaultWarehouseId(), f.getReorderPoint(), f.getSafetyStock());
    }
}

record ItemFactoryListItem(UUID itemId, String code, String name, ItemKind kind, String baseUom, ItemStatus itemStatus, boolean active,
                           UUID defaultWarehouseId, BigDecimal reorderPoint, BigDecimal safetyStock) { }
