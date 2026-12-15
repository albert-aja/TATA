package com.pms.inventory;

import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

/** Pure domain validation rules for physical stock counts and variance reconciliation. */
final class StockCountValidation {

    private StockCountValidation() { }

    static void requireStatus(String current, Set<String> allowed, String action) {
        if (!allowed.contains(current)) {
            throw new BusinessRuleException("Cannot " + action + " stock count in status " + current);
        }
    }

    static BigDecimal computeVariance(BigDecimal systemQty, BigDecimal countedQty) {
        requireNonNegativeCounted(countedQty);
        BigDecimal sys = systemQty == null ? BigDecimal.ZERO : systemQty;
        return countedQty.subtract(sys);
    }

    static void requireNonNegativeCounted(BigDecimal countedQty) {
        if (countedQty == null || countedQty.signum() < 0) {
            throw new BusinessRuleException("Counted quantity must be zero or positive");
        }
    }

    static void requireDifferentApprover(UUID submittedBy, UUID approver) {
        if (submittedBy != null && approver != null && submittedBy.equals(approver)) {
            throw new BusinessRuleException("The person who submitted the stock count cannot approve or reject it");
        }
    }

    static void requireAllLinesCounted(int lineCount, int uncountedCount) {
        if (lineCount == 0) {
            throw new BusinessRuleException("Stock count must contain at least one line before submitting");
        }
        if (uncountedCount > 0) {
            throw new BusinessRuleException(uncountedCount + " line(s) still have no counted quantity recorded");
        }
    }
}
