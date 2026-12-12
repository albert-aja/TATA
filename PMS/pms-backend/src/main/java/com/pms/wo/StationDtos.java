package com.pms.wo;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

record StationWorkstation(UUID id, UUID factoryId, String code, String name, String type, boolean active) { }

record StationShift(UUID id, String code, String name, LocalTime startTime, LocalTime endTime, int breakMinutes, boolean crossesMidnight) { }

record StationWorkOrder(UUID id, String no, UUID itemId, String itemCode, String itemName,
                       BigDecimal plannedQty, BigDecimal completedBaseQty, BigDecimal scrapQty,
                       String uom, String status, int priority, UUID outputWarehouseId,
                       int operationSeq, String operationName) { }

record StationResponse(StationWorkstation workstation,
                       StationShift currentShift,
                       List<StationWorkOrder> workOrders,
                       DowntimeEventResponse openDowntime,
                       List<DowntimeCategoryResponse> downtimeCategories) { }
