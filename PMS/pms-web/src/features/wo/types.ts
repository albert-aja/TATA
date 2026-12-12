export const WO_STATUSES = ["DRAFT", "PLANNED", "RELEASED", "IN_PROGRESS", "ON_HOLD", "COMPLETED", "CLOSED", "CANCELLED"] as const;
export type WoStatus = (typeof WO_STATUSES)[number];

export interface WorkOrderSummary {
  id: string; no: string; factoryId: string; itemId: string; itemCode: string; itemName: string; plannedQty: number; uom: string;
  status: WoStatus; plannedStart: string | null; priority: number; createdAt: string;
}
export interface WoOperation {
  seq: number; name: string; workstationType: string; workstationId: string | null; workstationCode: string | null; status: string; qcRequired: boolean; plannedMinutes: number;
}
export interface WoRequirement {
  lineNo: number; componentItemId: string; componentCode: string; componentName: string; requiredQty: number; uom: string; issueMethod: string; optional: boolean;
  issuedQty: number; consumedQty: number; returnedQty: number;
}
export interface StatusHistoryEntry { fromStatus: string | null; toStatus: string; reason: string | null; changedBy: string | null; changedAt: string }
export interface WorkOrder {
  id: string; no: string; factoryId: string; itemId: string; itemCode: string; itemName: string; plannedQty: number; uom: string; plannedBaseQty: number;
  status: WoStatus; plannedStart: string | null; plannedEnd: string | null; priority: number; outputWarehouseId: string | null;
  bomVersionId: string | null; routingVersionId: string | null; releasedBy: string | null; releasedAt: string | null; statusReason: string | null;
  createdBy: string; createdAt: string; version: number; operations: WoOperation[]; requirements: WoRequirement[]; history: StatusHistoryEntry[];
}
export interface WorkOrderInput {
  factoryId: string; itemId: string; plannedQty: number; uom: string; plannedStart?: string; plannedEnd?: string; priority?: number; outputWarehouseId?: string; version?: number;
}
export interface WorkOrderListParams { status?: WoStatus; factoryId?: string; q?: string }
