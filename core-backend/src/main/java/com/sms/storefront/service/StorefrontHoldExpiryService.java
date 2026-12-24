package com.sms.storefront.service;

import com.sms.inventory.ReservationService;
import com.sms.sales.SalesOrder;
import com.sms.sales.SalesOrderRepository;
import com.sms.sales.SalesOrderStatus;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Cancels online orders whose payment window has passed and frees the stock they were holding. */
@Slf4j
@Service
@RequiredArgsConstructor
public class StorefrontHoldExpiryService {

    private final SalesOrderRepository salesOrderRepository;
    private final ReservationService reservationService;
    private final OnlineOrderHolds holds;
    private final TransactionTemplate tx;

    @Scheduled(fixedDelayString = "${sms.storefront.hold.sweep-ms:60000}",
            initialDelayString = "${sms.storefront.hold.initial-delay-ms:60000}")
    public void sweep() {
        expireDueHolds(Instant.now());
    }

    /** Returns how many orders were cancelled. Each order has its own transaction, so one failure stops no other. */
    public int expireDueHolds(Instant now) {
        int cancelled = 0;
        for (UUID id : salesOrderRepository.findExpiredHoldIds(now)) {
            try {
                if (Boolean.TRUE.equals(tx.execute(status -> expire(id, now)))) {
                    cancelled++;
                }
            } catch (RuntimeException e) {
                log.error("Could not expire the hold of sales order {}", id, e);
            }
        }
        return cancelled;
    }

    private boolean expire(UUID id, Instant now) {
        SalesOrder order = salesOrderRepository.findByIdForUpdate(id).orElse(null);
        // re-check under the lock: a payment or another instance may have got here first
        if (order == null || order.getStatus() != SalesOrderStatus.CONFIRMED || order.isDepositPaid()
                || order.getPaymentExpiresAt() == null || !order.getPaymentExpiresAt().isBefore(now)) {
            return false;
        }
        order.setPaymentExpiresAt(null);
        if (holds.isBeingFulfilled(order)) {
            log.warn("Sales order {} passed its payment window but is being fulfilled; stock stays reserved",
                    order.getNumber());
            return false;
        }
        order.setStatus(SalesOrderStatus.CANCELLED);
        order.setCancelledAt(now);
        order.setCancelReason("Payment window expired");
        reservationService.releaseForSalesOrder(id);
        holds.cancelFulfillment(id);
        return true;
    }
}
