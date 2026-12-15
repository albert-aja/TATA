package com.pms.inventory;

import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Pure domain validation rules for internal transfers. */
final class TransferValidation {

    private TransferValidation() { }

    static void requireStatus(String current, Set<String> allowed, String action) {
        if (!allowed.contains(current)) {
            throw new BusinessRuleException("Cannot " + action + " transfer in status " + current);
        }
    }

    static void requireSameFactory(UUID fromFactoryId, UUID toFactoryId) {
        if (fromFactoryId == null || toFactoryId == null || !fromFactoryId.equals(toFactoryId)) {
            throw new BusinessRuleException("Internal transfers require both warehouses to belong to the same factory");
        }
    }

    static void requireDifferentLocation(UUID fromWarehouseId, UUID toWarehouseId, UUID fromBinId, UUID toBinId, int lineNo) {
        if (fromWarehouseId.equals(toWarehouseId) && Objects.equals(fromBinId, toBinId)) {
            throw new BusinessRuleException("Line " + lineNo + ": source and destination bin/warehouse cannot be identical");
        }
    }

    static void requirePositiveQty(BigDecimal qty, int lineNo) {
        if (qty == null || qty.signum() <= 0) {
            throw new BusinessRuleException("Line " + lineNo + ": transfer quantity must be positive");
        }
    }
}
