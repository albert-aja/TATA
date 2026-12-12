package com.pms.item;

import java.util.Optional;
import java.util.UUID;

/** The item module's public API for other modules. They never touch item tables or repositories. */
public interface ItemQuery {

    Optional<ItemInfo> find(UUID itemId);

    /** True when the item master is ACTIVE and the item is activated (active) in that factory. */
    boolean isActiveInFactory(UUID itemId, UUID factoryId);
}
