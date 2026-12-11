package com.pms.inventory;

import java.math.BigDecimal;
import java.util.UUID;

/** Outcome of a posting. {@code duplicate} means the same source line was already posted and nothing changed. */
public record PostingResult(UUID ledgerId, boolean duplicate, BigDecimal qtyBase, BigDecimal balanceAfter) {
}
