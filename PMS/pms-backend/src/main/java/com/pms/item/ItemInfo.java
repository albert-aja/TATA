package com.pms.item;

import java.util.Map;
import java.util.UUID;

/** Read-only view of an item for other modules (inventory, production). */
public record ItemInfo(UUID id, String code, String name, String baseUom, boolean lotTracked, boolean serialTracked,
                       Integer shelfLifeDays, boolean active, String kind,
                       Map<String, Object> lotPolicy, Map<String, Object> serialPolicy) {

    public ItemInfo(UUID id, String code, String name, String baseUom, boolean lotTracked, boolean serialTracked,
                    Integer shelfLifeDays, boolean active, String kind) {
        this(id, code, name, baseUom, lotTracked, serialTracked, shelfLifeDays, active, kind, null, null);
    }
}
