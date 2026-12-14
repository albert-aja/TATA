package com.pms.inventory;

import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

enum TransferType {
    INTERNAL_SAME_ENTITY,
    INTERCOMPANY,
    EXTERNAL_SALE
}

enum ShipToPartyType {
    CUSTOMER,
    STORE,
    WAREHOUSE,
    OTHER
}

enum ShipmentStatus {
    DRAFT,
    PICKED,
    STAGED,
    LOADED,
    DISPATCHED,
    RECEIVED_PARTIAL,
    RECEIVED_FULL,
    CLOSED,
    CANCELLED
}

final class ShipmentValidation {

    private ShipmentValidation() { }

    static TransferType deriveTransferType(String fromLegalEntityRef, String toLegalEntityRef) {
        if (toLegalEntityRef == null || toLegalEntityRef.isBlank()) {
            return TransferType.EXTERNAL_SALE;
        }
        String from = fromLegalEntityRef == null ? "" : fromLegalEntityRef.trim().toUpperCase(Locale.ROOT);
        String to = toLegalEntityRef.trim().toUpperCase(Locale.ROOT);
        return from.equals(to) ? TransferType.INTERNAL_SAME_ENTITY : TransferType.INTERCOMPANY;
    }

    static void requireStatus(ShipmentStatus actual, Set<ShipmentStatus> allowed, String action) {
        if (!allowed.contains(actual)) {
            throw new BusinessRuleException("Cannot " + action + " shipment in status " + actual);
        }
    }

    static List<String> validateLineSerials(boolean serialTracked, BigDecimal qtyBase,
                                            List<String> serials, Set<String> seenInShipment) {
        if (!serialTracked) {
            if (serials != null && !serials.isEmpty()) {
                throw new BusinessRuleException("Serial numbers supplied for non-serial-tracked item");
            }
            return List.of();
        }
        if (serials == null || serials.isEmpty()) {
            throw new BusinessRuleException("Serial numbers required for serial-tracked item");
        }
        int expected;
        try {
            expected = qtyBase.stripTrailingZeros().intValueExact();
        } catch (ArithmeticException e) {
            throw new BusinessRuleException("Serial-tracked dispatch quantity must be a whole number in base UoM");
        }
        List<String> cleaned = serials.stream()
                .map(s -> s == null ? "" : s.trim())
                .filter(s -> !s.isEmpty())
                .toList();
        if (cleaned.size() != serials.size() || cleaned.size() != expected) {
            throw new BusinessRuleException("Serial count (" + cleaned.size() + ") must match base quantity (" + expected + ")");
        }
        Set<String> local = new HashSet<>();
        for (String s : cleaned) {
            if (!local.add(s)) {
                throw new BusinessRuleException("Duplicate serial in line: " + s);
            }
            if (seenInShipment != null && !seenInShipment.add(s)) {
                throw new BusinessRuleException("Serial " + s + " appears multiple times in the same shipment");
            }
        }
        return cleaned;
    }
}
