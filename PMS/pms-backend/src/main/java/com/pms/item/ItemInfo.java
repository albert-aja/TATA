package com.pms.item;

import java.util.Map;
import java.util.UUID;

/** Read-only view of an item for other modules (inventory, production, quality, costing). */
public record ItemInfo(UUID id, String code, String name, String baseUom, boolean lotTracked, boolean serialTracked,
                       Integer shelfLifeDays, boolean active, String kind,
                       Map<String, Object> lotPolicy, Map<String, Object> serialPolicy, UUID categoryId,
                       String gtin, String costGranularity) {

    public ItemInfo(UUID id, String code, String name, String baseUom, boolean lotTracked, boolean serialTracked,
                    Integer shelfLifeDays, boolean active, String kind) {
        this(id, code, name, baseUom, lotTracked, serialTracked, shelfLifeDays, active, kind, null, null, null, null, "LOT");
    }

    public ItemInfo(UUID id, String code, String name, String baseUom, boolean lotTracked, boolean serialTracked,
                    Integer shelfLifeDays, boolean active, String kind,
                    Map<String, Object> lotPolicy, Map<String, Object> serialPolicy) {
        this(id, code, name, baseUom, lotTracked, serialTracked, shelfLifeDays, active, kind, lotPolicy, serialPolicy, null, null, "LOT");
    }

    public ItemInfo(UUID id, String code, String name, String baseUom, boolean lotTracked, boolean serialTracked,
                    Integer shelfLifeDays, boolean active, String kind,
                    Map<String, Object> lotPolicy, Map<String, Object> serialPolicy, UUID categoryId) {
        this(id, code, name, baseUom, lotTracked, serialTracked, shelfLifeDays, active, kind, lotPolicy, serialPolicy, categoryId, null, "LOT");
    }
}
