package com.pms.item;

import java.util.UUID;

/** Read-only view of an item for other modules (inventory, production). */
public record ItemInfo(UUID id, String code, String name, String baseUom, boolean lotTracked, boolean serialTracked,
                       Integer shelfLifeDays, boolean active, String kind) {
}
