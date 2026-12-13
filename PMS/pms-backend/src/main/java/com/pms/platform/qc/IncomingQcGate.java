package com.pms.platform.qc;

import java.math.BigDecimal;
import java.util.UUID;

/** Platform seam allowing procurement to query incoming QC plans and open incoming inspections without coupling to com.pms.qc. */
public interface IncomingQcGate {

    boolean requiresIncomingQc(UUID itemId, UUID categoryId);

    UUID openIncomingInspection(UUID factoryId, UUID receiptLineId, UUID itemId, UUID lotId, String lotNo, BigDecimal qty, String uom);
}
