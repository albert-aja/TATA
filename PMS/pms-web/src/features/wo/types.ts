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
  reservedQty?: number; issuedQty: number; consumedQty: number; returnedQty: number; scrappedQty: number;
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
export interface WorkOrderListParams { status?: WoStatus; factoryId?: string; q?: string; page?: number; size?: number }

export interface ExecLineInput { lineNo: number; qty: number; binId?: string; lotId?: string; reasonCode?: string; expiredOverrideReason?: string }
export interface WarehouseLinesInput { warehouseId: string; lines: ExecLineInput[] }
export interface UseLinesInput { lines: ExecLineInput[] }
export interface OutputInput { warehouseId?: string; binId?: string; qty: number; uom?: string; lotNo?: string; manufacturedAt?: string; expiresAt?: string; serials?: string[] }
export interface Movement {
  id: string; kind: "ISSUE" | "RETURN" | "CONSUME" | "SCRAP" | "OUTPUT"; docNo: string; lineNo: number | null; itemId: string; itemCode: string; lotId: string | null; lotNo: string | null;
  qty: number; uom: string; warehouseId: string | null; binId: string | null; ledgerId: string | null; reasonCode: string | null; serials: string[]; recordedBy: string; recordedAt: string;
}
export interface ExecutionResult { duplicate: boolean; workOrder: WorkOrder; movements: Movement[] }
export interface PalletSummaryRef { palletId: string; code: string; warehouseId: string; binId: string | null; status: string }
export interface GenealogyInput {
  componentItemId: string; componentCode: string; lotId: string | null; lotNo: string | null; issuedQty: number; returnedQty: number; consumedQty: number; scrappedQty: number;
  serials?: string[]; pallets?: PalletSummaryRef[];
}
export interface GenealogyOutput {
  itemId: string; itemCode: string; lotId: string | null; lotNo: string | null; qty: number;
  serials?: string[]; pallets?: PalletSummaryRef[];
}
export interface Genealogy { workOrderId: string; workOrderNo: string; inputs: GenealogyInput[]; outputs: GenealogyOutput[] }
export interface TraceEntry {
  workOrderId: string; workOrderNo: string; factoryId: string; role: "INPUT" | "OUTPUT"; qty: number;
  outputs: GenealogyOutput[]; inputs: GenealogyInput[];
}
export interface TraceParams { lotId?: string; lotNo?: string; serialNo?: string; palletCode?: string; page?: number; size?: number }
export type ExecKind = "issues" | "returns" | "consumptions" | "scraps" | "outputs";

export interface Reservation {
  id: string; factoryId: string; warehouseId: string; binId: string | null; itemId: string; itemCode: string; itemName: string; baseUom: string;
  lotId: string | null; lotNo: string | null; lotExpiresAt: string | null; inventoryClass: string;
  qtyReserved: number; qtyFulfilled: number; qtyRemaining: number; status: "ACTIVE" | "PARTIAL" | "CONSUMED" | "RELEASED";
  sourceDocType: string; sourceDocId: string; sourceLineId: string | null; createdAt: string; releasedAt: string | null; releaseReason: string | null;
}
export interface ReserveLineInput { lineNo: number; qty: number; binId?: string; lotId?: string }
export interface ReserveInput { warehouseId?: string; lines?: ReserveLineInput[] }
export interface ShortageEntry { lineNo: number; componentItemId: string; componentCode: string; requestedQty: number; reservedQty: number; shortQty: number }
export interface ReservationActionResult { workOrder: WorkOrder; reservations: Reservation[]; shortages: ShortageEntry[] }

export type DefectSeverity = "MINOR" | "MAJOR" | "CRITICAL";
export interface DefectInput {
  operationSeq?: number; lotId?: string; lotNo?: string; qty: number; defectCode: string; severity?: DefectSeverity; note?: string; serials?: string[];
}
export interface Defect {
  id: string; docNo: string; operationSeq: number | null; itemId: string; itemCode: string; lotId: string | null; lotNo: string | null;
  qty: number; uom: string; defectCode: string; severity: DefectSeverity; note: string | null; serials: string[]; recordedBy: string | null; recordedAt: string;
}
export interface DefectExecutionResult { duplicate: boolean; workOrder: WorkOrder; defect: Defect }
