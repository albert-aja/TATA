package com.pms.platform.cost;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Platform port letting costing read work-order execution facts without depending on {@code com.pms.wo}. */
public interface WorkOrderCostPort {

    record WoOpFact(UUID id, int seq, String name, UUID workstationId, String status,
                    BigDecimal plannedMinutes, BigDecimal actualMinutes) { }

    record WoMaterialFact(UUID id, UUID componentItemId, String componentCode, String uom,
                          BigDecimal requiredQty, BigDecimal issuedQty, BigDecimal consumedQty,
                          BigDecimal returnedQty, BigDecimal scrappedQty, boolean optional) { }

    record WoMovementFact(UUID id, String kind, UUID itemId, String itemCode, UUID lotId, String lotNo,
                          String uom, BigDecimal qtyBase, UUID ledgerId, String reasonCode,
                          List<String> serials, Instant recordedAt) { }

    record WoCostSnapshot(UUID woId, String woNo, UUID factoryId, UUID itemId, String itemCode,
                          String status, BigDecimal plannedBaseQty, BigDecimal completedBaseQty,
                          Instant actualStart, Instant actualEnd,
                          List<WoOpFact> operations,
                          List<WoMaterialFact> materials,
                          List<WoMovementFact> movements) { }

    Optional<WoCostSnapshot> findWorkOrder(UUID woId);
}
