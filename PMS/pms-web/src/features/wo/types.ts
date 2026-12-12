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
  issuedQty: number; consumedQty: number; returnedQty: number; scrappedQty: number;
}
export interface StatusHistoryEntry { fromStatus: string | null; toStatus: string; reason: string | null; changedBy: string | null; changedAt: string }
export interface WorkOrder {
  id: string; no: string; factoryId: string; itemId: string; itemCode: string; itemName: string; plannedQty: number; uom: string; plannedBaseQty: number;
  status: WoStatus; plannedStart: string | null; plannedEnd: string | null; priority: number; outputWarehouseId: string | null;
  bomVersionId: string | null; routingVersionId: string | null; releasedBy: string | null; releasedAt: string | null; statusReason: string | null;
  createdBy: string; createdAt: string; version: number; completedBaseQty: number; actualStart: string | null; actualEnd: string | null; operations: WoOperation[]; requirements: WoRequirement[]; history: StatusHistoryEntry[];
}
export interface WorkOrderInput {
  factoryId: string; itemId: string; plannedQty: number; uom: string; plannedStart?: string; plannedEnd?: string; priority?: number; outputWarehouseId?: string; version?: number;
}
export interface WorkOrderListParams { status?: WoStatus; factoryId?: string; q?: string }

export interface ExecLineInput { lineNo: number; qty: number; binId?: string; lotId?: string; reasonCode?: string }
export interface WarehouseLinesInput { warehouseId: string; lines: ExecLineInput[] }
export interface UseLinesInput { lines: ExecLineInput[] }
export interface OutputInput { warehouseId?: string; binId?: string; qty: number; uom?: string; lotNo?: string; manufacturedAt?: string; expiresAt?: string }
export interface Movement {
  id: string; kind: "ISSUE" | "RETURN" | "CONSUME" | "SCRAP" | "OUTPUT"; docNo: string; lineNo: number | null; itemId: string; itemCode: string; lotId: string | null; lotNo: string | null;
  qty: number; uom: string; warehouseId: string | null; binId: string | null; ledgerId: string | null; reasonCode: string | null; serials: string[]; recordedBy: string; recordedAt: string;
}
export interface ExecutionResult { duplicate: boolean; workOrder: WorkOrder; movements: Movement[] }
export interface GenealogyInput {
  componentItemId: string; componentCode: string; lotId: string | null; lotNo: string | null; issuedQty: number; returnedQty: number; consumedQty: number; scrappedQty: number;
}
export interface GenealogyOutput { itemId: string; itemCode: string; lotId: string | null; lotNo: string | null; qty: number }
export interface Genealogy { workOrderId: string; workOrderNo: string; inputs: GenealogyInput[]; outputs: GenealogyOutput[] }
export type ExecKind = "issues" | "returns" | "consumptions" | "scraps" | "outputs";
