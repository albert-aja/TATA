package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Lines are posted in a global, deterministic order of their balance keys so concurrent approvals cannot deadlock. */
class AdjustmentLineOrderTest {

    private static AdjustmentLineResponse line(int no, UUID item, UUID bin, String lot, String cls) {
        return new AdjustmentLineResponse(no, item, "I", bin, lot, null, null, null, BigDecimal.ONE, "PCS", cls, List.of());
    }

    @Test void linesAreOrderedByItemThenBinThenLotThenClassThenLineNo() {
        UUID a = new UUID(0, 1), b = new UUID(0, 2), bin1 = new UUID(0, 5), bin2 = new UUID(0, 6);
        List<AdjustmentLineResponse> lines = new ArrayList<>(List.of(
                line(1, b, null, null, "RAW"), line(2, a, bin2, "L2", "RAW"), line(3, a, bin1, "L9", "RAW"), line(4, a, null, null, "RAW"),
                line(5, a, bin1, "L1", "RAW"), line(6, a, bin1, "L1", "FG")));
        lines.sort(AdjustmentService.postingOrder());
        assertThat(lines.stream().map(AdjustmentLineResponse::lineNo).toList()).containsExactly(4, 6, 5, 3, 2, 1);
    }

    @Test void theSameLinesInAnyInputOrderYieldTheSamePostingOrder() {
        UUID a = new UUID(0, 1), b = new UUID(0, 2);
        List<AdjustmentLineResponse> one = new ArrayList<>(List.of(line(1, a, null, null, "RAW"), line(2, b, null, null, "RAW")));
        List<AdjustmentLineResponse> two = new ArrayList<>(List.of(line(1, b, null, null, "RAW"), line(2, a, null, null, "RAW")));
        one.sort(AdjustmentService.postingOrder());
        two.sort(AdjustmentService.postingOrder());
        assertThat(one.stream().map(AdjustmentLineResponse::itemId).toList()).isEqualTo(two.stream().map(AdjustmentLineResponse::itemId).toList());
    }
}
