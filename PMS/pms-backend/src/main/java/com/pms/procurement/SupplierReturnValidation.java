package com.pms.procurement;

import com.pms.inventory.InventoryClass;
import com.pms.platform.web.BusinessRuleException;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Pure validation rules for supplier returns (unit-tested without database). */
final class SupplierReturnValidation {

    static final Set<String> DISPOSITIONS = Set.of("RETURN", "CREDIT_ONLY", "REPLACE");
    static final Set<InventoryClass> ALLOWED_CLASSES = Set.of(
            InventoryClass.RAW, InventoryClass.PACKAGING, InventoryClass.REJECTED);

    private SupplierReturnValidation() { }

    static String normalizeDisposition(String raw) {
        if (raw == null || raw.isBlank()) {
            return "RETURN";
        }
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if (!DISPOSITIONS.contains(s)) {
            throw new BusinessRuleException("Supplier return disposition must be RETURN, CREDIT_ONLY, or REPLACE");
        }
        return s;
    }

    static InventoryClass normalizeInventoryClass(String raw) {
        if (raw == null || raw.isBlank()) {
            return InventoryClass.RAW;
        }
        InventoryClass cls;
        try {
            cls = InventoryClass.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown inventory class: " + raw);
        }
        if (!ALLOWED_CLASSES.contains(cls)) {
            throw new BusinessRuleException("Supplier return inventoryClass must be RAW, PACKAGING, or REJECTED");
        }
        return cls;
    }

    static void requireDifferentActor(UUID submitter, UUID actor, String action) {
        if (Objects.equals(submitter, actor)) {
            throw new BusinessRuleException("FOUR_EYES_VIOLATION",
                    "You cannot " + action + " your own supplier return submission");
        }
    }
}
