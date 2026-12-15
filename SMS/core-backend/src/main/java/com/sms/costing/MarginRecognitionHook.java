package com.sms.costing;

import java.math.BigDecimal;
import java.util.UUID;

/** Hook invoked on customer delivery/pickup handover and PMS snapshot restatement. */
public interface MarginRecognitionHook {

    void onDeliveryItemDelivered(
            UUID deliveryItemId,
            UUID stockUnitId,
            UUID salesOrderItemId,
            UUID storeId,
            UUID sellerLegalEntityId,
            BigDecimal grossPrice,
            BigDecimal financingComponent,
            BigDecimal netPrice);

    void onStorefrontPickupHandover(UUID fulfillmentGroupId, UUID salesOrderId);

    void restateForSnapshot(UUID snapshotId, String reason);
}
