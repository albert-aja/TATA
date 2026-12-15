package com.sms.costing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Deterministic commercial margin math and SHA-256 hash utility (ADR-018 §15.3).
 *
 * Rules:
 * - Gross margin % = (netPrice - cost) / netPrice * 100
 * - Markup %       = (netPrice - cost) / cost * 100
 * - netPrice must exclude financing charges, interest, installment fees, and tax.
 * - PENDING or UNKNOWN cost yields null margins (never defaulted to 0).
 * - Currency mismatch rejects margin calculation with CURRENCY_MISMATCH.
 */
public final class MarginCalculator {

    public record MarginMetrics(
            BigDecimal grossMarginAmount,
            BigDecimal grossMarginPct,
            BigDecimal markupPct,
            boolean currencyMismatch,
            String errorCode) { }

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private MarginCalculator() { }

    public static BigDecimal netProductPrice(BigDecimal grossPrice,
                                             BigDecimal orderDiscountShare,
                                             BigDecimal financingComponent) {
        BigDecimal gross = grossPrice == null ? BigDecimal.ZERO : grossPrice;
        BigDecimal discount = orderDiscountShare == null ? BigDecimal.ZERO : orderDiscountShare;
        BigDecimal financing = financingComponent == null ? BigDecimal.ZERO : financingComponent;
        return gross.subtract(discount).subtract(financing).setScale(2, RoundingMode.HALF_UP);
    }

    public static MarginMetrics compute(BigDecimal netPrice,
                                        String priceCurrency,
                                        BigDecimal costAmount,
                                        String costCurrency,
                                        String costStatus) {
        if (costAmount == null || "PENDING".equals(costStatus) || "UNKNOWN".equals(costStatus)) {
            return new MarginMetrics(null, null, null, false, null);
        }
        String pCur = priceCurrency == null ? "IDR" : priceCurrency.trim().toUpperCase();
        String cCur = costCurrency == null ? "IDR" : costCurrency.trim().toUpperCase();
        if (!pCur.equals(cCur)) {
            return new MarginMetrics(null, null, null, true, "CURRENCY_MISMATCH");
        }
        if (netPrice == null) {
            return new MarginMetrics(null, null, null, false, null);
        }

        BigDecimal gmAmount = netPrice.subtract(costAmount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal gmPct = netPrice.compareTo(BigDecimal.ZERO) > 0
                ? gmAmount.multiply(HUNDRED).divide(netPrice, 4, RoundingMode.HALF_UP)
                : null;
        BigDecimal mkPct = costAmount.compareTo(BigDecimal.ZERO) > 0
                ? gmAmount.multiply(HUNDRED).divide(costAmount, 4, RoundingMode.HALF_UP)
                : null;
        return new MarginMetrics(gmAmount, gmPct, mkPct, false, null);
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
