package com.pms.wo;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pure OEE-lite calculator implementing anti-misleading guards per docs/architecture/10-operational-capabilities.md §4.3.
 */
final class OeeCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int RATIO_SCALE = 8;

    record OeeInput(
            int plannedShiftMinutes,
            long unplannedDowntimeSeconds,
            long plannedDowntimeSeconds,
            BigDecimal goodQty,
            BigDecimal defectQty,
            BigDecimal weightedIdealCycleSeconds,
            boolean missingIdealCycle,
            boolean hasStaleOpenDowntime) { }

    record OeeResult(
            String dataStatus,
            String insufficientReason,
            BigDecimal availabilityPct,
            BigDecimal performancePct,
            BigDecimal qualityPct,
            BigDecimal oeePct,
            long runTimeSeconds) { }

    private OeeCalculator() { }

    static OeeResult compute(OeeInput in) {
        if (in.plannedShiftMinutes() <= 0) {
            return insufficient("No shift calendar coverage in period", 0L);
        }
        if (in.hasStaleOpenDowntime()) {
            return insufficient("Unclosed downtime event spans past reporting horizon", 0L);
        }
        long plannedSec = in.plannedShiftMinutes() * 60L;
        long runSec = Math.max(0L, plannedSec - Math.max(0L, in.unplannedDowntimeSeconds()));
        if (runSec <= 0L) {
            return insufficient("Zero net run time after unplanned downtime", 0L);
        }
        BigDecimal good = in.goodQty() == null ? BigDecimal.ZERO : in.goodQty().max(BigDecimal.ZERO);
        BigDecimal defect = in.defectQty() == null ? BigDecimal.ZERO : in.defectQty().max(BigDecimal.ZERO);
        BigDecimal totalQty = good.add(defect);
        if (totalQty.signum() <= 0) {
            return insufficient("No production output recorded in period", runSec);
        }
        if (in.missingIdealCycle() || in.weightedIdealCycleSeconds() == null || in.weightedIdealCycleSeconds().signum() <= 0) {
            return insufficient("Missing ideal cycle time on routing operation", runSec);
        }

        BigDecimal availRatio = BigDecimal.valueOf(runSec).divide(BigDecimal.valueOf(plannedSec), RATIO_SCALE, RoundingMode.HALF_UP);
        BigDecimal perfRatio = in.weightedIdealCycleSeconds().multiply(totalQty).divide(BigDecimal.valueOf(runSec), RATIO_SCALE, RoundingMode.HALF_UP);
        BigDecimal qualRatio = good.divide(totalQty, RATIO_SCALE, RoundingMode.HALF_UP);
        BigDecimal oeeRatio = availRatio.multiply(perfRatio).multiply(qualRatio);

        return new OeeResult(
                "COMPUTED",
                null,
                toPct(availRatio),
                toPct(perfRatio),
                toPct(qualRatio),
                toPct(oeeRatio),
                runSec);
    }

    private static BigDecimal toPct(BigDecimal ratio) {
        return ratio.multiply(HUNDRED).setScale(1, RoundingMode.HALF_UP);
    }

    private static OeeResult insufficient(String reason, long runTimeSeconds) {
        return new OeeResult("INSUFFICIENT_DATA", reason, null, null, null, null, runTimeSeconds);
    }
}
