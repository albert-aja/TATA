package com.sms.storefront.service;

import com.sms.delivery.DeliveryOrderRepository;
import com.sms.finance.CustomerPaymentRepository;
import com.sms.inventory.SalesOrderItemStockUnitRepository;
import com.sms.sales.SalesOrder;
import com.sms.sales.SalesOrderItemRepository;
import com.sms.storefront.repository.FulfillmentGroupRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** What has to be checked and undone before an unpaid online order can be cancelled. */
@Component
@RequiredArgsConstructor
public class OnlineOrderHolds {

    private final CustomerPaymentRepository paymentRepository;
    private final DeliveryOrderRepository deliveryOrderRepository;
    private final SalesOrderItemRepository itemRepository;
    private final SalesOrderItemStockUnitRepository allocationRepository;
    private final FulfillmentGroupRepository fulfillmentGroupRepository;

    /** True once money or goods have moved, or staff have started on the order: a person must decide then. */
    public boolean isBeingFulfilled(SalesOrder order) {
        return !paymentRepository.findBySalesOrderIdOrderByPaidAtDesc(order.getId()).isEmpty()
                || !deliveryOrderRepository.findBySalesOrderIdOrderByCreatedAtDesc(order.getId()).isEmpty()
                // pickup handover does not check payment, so a completed group means the goods are gone
                || fulfillmentGroupRepository.findBySalesOrderIdOrderByGroupNumberAsc(order.getId()).stream()
                        .anyMatch(group -> "COMPLETED".equalsIgnoreCase(group.getStatus()))
                || itemRepository.findBySalesOrderId(order.getId()).stream()
                        .anyMatch(item -> !allocationRepository
                                .findBySalesOrderItemIdAndReleasedAtIsNull(item.getId()).isEmpty());
    }

    public void cancelFulfillment(UUID salesOrderId) {
        fulfillmentGroupRepository.findBySalesOrderIdOrderByGroupNumberAsc(salesOrderId)
                .forEach(group -> group.setStatus("CANCELLED"));
    }
}
