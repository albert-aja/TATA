package com.pms.bom;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The bom module's public API for production modules (work orders). They never touch bom tables. */
public interface BomQuery {

    record Line(int lineNo, UUID componentItemId, BigDecimal qtyPerBase, String uom, BigDecimal scrapPct, String issueMethod, boolean optional) { }

    record ApprovedBom(UUID bomId, UUID versionId, int versionNo, BigDecimal baseQty, String baseUom, BigDecimal yieldPct, List<Line> lines) { }

    /** The currently APPROVED version for an item, if any. */
    Optional<ApprovedBom> currentApproved(UUID itemId);
}
