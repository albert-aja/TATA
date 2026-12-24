package com.sms.storefront.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** How long an unpaid online order keeps its stock, and how many such holds one customer may have. */
@Component
public class StorefrontHoldPolicy {

    private final Duration qris;
    private final Duration virtualAccount;
    private final Duration other;
    private final int maxOpenHolds;

    public StorefrontHoldPolicy(@Value("${sms.storefront.hold.qris-minutes:30}") long qrisMinutes,
                                @Value("${sms.storefront.hold.va-minutes:180}") long vaMinutes,
                                @Value("${sms.storefront.hold.default-minutes:1440}") long defaultMinutes,
                                @Value("${sms.storefront.hold.max-open:3}") int maxOpenHolds) {
        this.qris = Duration.ofMinutes(qrisMinutes);
        this.virtualAccount = Duration.ofMinutes(vaMinutes);
        this.other = Duration.ofMinutes(defaultMinutes);
        this.maxOpenHolds = maxOpenHolds;
    }

    /** Null means the hold does not expire: nothing has to be paid up front. */
    public Instant expiresAt(String paymentMethod, BigDecimal requiredDeposit, Instant now) {
        if (requiredDeposit.signum() == 0) {
            return null;
        }
        if ("QRIS".equalsIgnoreCase(paymentMethod)) {
            return now.plus(qris);
        }
        return now.plus("BANK_TRANSFER_VA".equalsIgnoreCase(paymentMethod) ? virtualAccount : other);
    }

    public int maxOpenHolds() {
        return maxOpenHolds;
    }
}
