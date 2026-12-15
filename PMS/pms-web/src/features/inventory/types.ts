export const INVENTORY_CLASSES = ["RAW", "WIP", "FG", "REJECTED", "SCRAP", "PACKAGING", "IN_TRANSIT_OUT"] as const;
export type InventoryClass = (typeof INVENTORY_CLASSES)[number];

export interface StockRow {
  factoryId: string;
  warehouseId: string;
  binId: string | null;
  itemId: string;
  itemCode: string;
  itemName: string;
  baseUom: string;
  lotId: string | null;
  lotNo: string | null;
  expiresAt: string | null;
  inventoryClass: InventoryClass;
  qtyOnHand: number;
  qtyReserved?: number;
  qtyAvailable?: number;
}
export interface StockParams { factoryId?: string; warehouseId?: string; binId?: string; itemId?: string; lotId?: string; inventoryClass?: InventoryClass }

export interface LedgerRow {
  id: string;
  occurredAt: string;
  warehouseId: string;
  binId: string | null;
  itemId: string;
  itemCode: string;
  lotId: string | null;
  lotNo: string | null;
  inventoryClass: InventoryClass;
  movementKind: string;
  qtyDelta: number;
  uom: string;
  qtyDeltaBase: number;
  sourceDocType: string;
  sourceDocId: string;
  reversesLedgerId: string | null;
  serials: string[];
}
export interface LedgerParams { factoryId?: string; warehouseId?: string; itemId?: string; from?: string; to?: string; limit?: number }

export interface Mismatch {
  warehouseId: string;
  binId: string | null;
  itemId: string;
  lotId: string | null;
  inventoryClass: InventoryClass;
  ledgerQty: number;
  balanceQty: number;
}

export type AdjustmentStatus = "DRAFT" | "SUBMITTED" | "APPROVED" | "POSTED" | "REJECTED" | "CANCELLED";

export interface AdjustmentLine {
  lineNo: number;
  itemId: string;
  itemCode: string;
  binId: string | null;
  lotNo: string | null;
  lotId: string | null;
  manufacturedAt: string | null;
  expiresAt: string | null;
  qtyDelta: number;
  uom: string;
  inventoryClass: InventoryClass;
  serials: string[];
}
export interface Adjustment {
  id: string;
  no: string;
  factoryId: string;
  warehouseId: string;
  reason: string;
  status: AdjustmentStatus;
  createdBy: string | null;
  submittedBy: string | null;
  approvedBy: string | null;
  decidedAt: string | null;
  decisionNote: string | null;
  version: number;
  lines: AdjustmentLine[];
}
export interface AdjustmentSummary {
  id: string;
  no: string;
  factoryId: string;
  warehouseId: string;
  reason: string;
  status: AdjustmentStatus;
  createdBy: string | null;
  createdAt: string;
  lineCount: number;
}
export interface AdjustmentLineInput {
  itemId: string;
  binId?: string | null;
  lotNo?: string | null;
  manufacturedAt?: string | null;
  expiresAt?: string | null;
  qtyDelta: number;
  uom: string;
  inventoryClass?: InventoryClass;
  serials?: string[];
}
export interface AdjustmentInput { warehouseId: string; reason: string; lines: AdjustmentLineInput[] }
export interface AdjustmentListParams { status?: AdjustmentStatus; warehouseId?: string }

export type TransferStatus = "DRAFT" | "POSTED" | "CANCELLED";
export interface TransferLineRequest {
  itemId: string;
  fromBinId?: string | null;
  toBinId?: string | null;
  lotId?: string | null;
  lotNo?: string | null;
  inventoryClass: InventoryClass;
  qty: number;
  uom: string;
  serials?: string[];
}
export interface TransferRequest {
  fromWarehouseId: string;
  toWarehouseId: string;
  reason?: string;
  lines: TransferLineRequest[];
}
export interface TransferSummary {
  id: string;
  no: string;
  factoryId: string;
  fromWarehouseId: string;
  toWarehouseId: string;
  status: TransferStatus;
  reason: string | null;
  postedBy: string | null;
  postedAt: string | null;
  createdAt: string;
  lineCount: number;
}
export interface TransferLine {
  lineNo: number;
  itemId: string;
  itemCode: string;
  fromBinId: string | null;
  toBinId: string | null;
  lotId: string | null;
  lotNo: string | null;
  inventoryClass: InventoryClass;
  qty: number;
  uom: string;
  serials: string[];
}
export interface TransferDetail extends TransferSummary {
  version: number;
  lines: TransferLine[];
  duplicate: boolean;
}

export type StockCountStatus = "OPEN" | "SUBMITTED" | "POSTED" | "REJECTED" | "CANCELLED";
export type StockCountType = "CYCLE" | "FULL" | "SPOT";
export interface StockCountSummary {
  id: string;
  no: string;
  factoryId: string;
  warehouseId: string;
  binId: string | null;
  countType: StockCountType;
  status: StockCountStatus;
  reason: string | null;
  submittedBy: string | null;
  approvedBy: string | null;
  createdAt: string;
  lineCount: number;
}
export interface StockCountLine {
  lineNo: number;
  itemId: string;
  itemCode: string;
  binId: string | null;
  lotId: string | null;
  lotNo: string | null;
  inventoryClass: InventoryClass;
  systemQty: number;
  countedQty: number | null;
  varianceQty: number | null;
  uom: string;
  serialsCounted: string[];
  note: string | null;
}
export interface StockCountDetail extends StockCountSummary {
  decidedAt: string | null;
  decisionNote: string | null;
  version: number;
  lines: StockCountLine[];
  duplicate: boolean;
}
export interface CreateStockCountInput {
  warehouseId: string;
  binId?: string | null;
  countType?: StockCountType;
  reason?: string;
}
export interface RecordCountLineInput {
  lineNo?: number;
  itemId: string;
  binId?: string | null;
  lotId?: string | null;
  inventoryClass: InventoryClass;
  countedQty: number;
  note?: string;
}
