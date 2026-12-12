package com.pms.item;

import java.util.UUID;

/**
 * Implemented by modules that hold history for an item (e.g. inventory). While any checker reports the item as used,
 * its tracking configuration cannot change. This keeps the dependency pointing from those modules to item.
 */
public interface ItemUsageChecker {
    boolean isUsed(UUID itemId);
}
