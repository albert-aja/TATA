package com.sms.costing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sms.costing.MarginCalculator.MarginMetrics;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MarginCalculatorTest {

    @Test
    void computesGrossMarginPctAndMarkupExcludingFinancing() {
        BigDecimal net = MarginCalculator.netProductPrice(
                new BigDecimal("1200000"),
                new BigDecimal("50000"),
                new BigDecimal("150000"));
        assertEquals(new BigDecimal("1000000.00"), net);

        MarginMetrics m = MarginCalculator.compute(
                net, "IDR", new BigDecimal("800000"), "IDR", "KNOWN");
        assertFalse(m.currencyMismatch());
        assertEquals(new BigDecimal("200000.00"), m.grossMarginAmount());
        assertEquals(new BigDecimal("20.0000"), m.grossMarginPct());
        assertEquals(new BigDecimal("25.0000"), m.markupPct());
    }

    @Test
    void returnsNullForPendingOrUnknownCostNeverZero() {
        MarginMetrics pending = MarginCalculator.compute(
                new BigDecimal("1000000"), "IDR", null, "IDR", "PENDING");
        assertNull(pending.grossMarginAmount());
        assertNull(pending.grossMarginPct());
        assertNull(pending.markupPct());
        assertFalse(pending.currencyMismatch());

        MarginMetrics unknown = MarginCalculator.compute(
                new BigDecimal("1000000"), "IDR", new BigDecimal("500000"), "IDR", "UNKNOWN");
        assertNull(unknown.grossMarginAmount());
    }

    @Test
    void rejectsCurrencyMismatchWithoutZeroFallback() {
        MarginMetrics mismatch = MarginCalculator.compute(
                new BigDecimal("1000000"), "IDR", new BigDecimal("50"), "USD", "KNOWN");
        assertTrue(mismatch.currencyMismatch());
        assertEquals("CURRENCY_MISMATCH", mismatch.errorCode());
        assertNull(mismatch.grossMarginAmount());
        assertNull(mismatch.grossMarginPct());
    }
}
