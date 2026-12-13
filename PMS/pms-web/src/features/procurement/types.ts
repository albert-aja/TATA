export interface Supplier { id: string; code: string; name: string; contact: string | null; paymentTerms: string | null; active: boolean; version: number }
export interface SupplierInput { code: string; name: string; contact?: string; paymentTerms?: string }
export interface SupplierUpdate { name: string; contact?: string; paymentTerms?: string; version: number }

export type PoStatus = "DRAFT" | "SUBMITTED" | "APPROVED" | "PARTIAL" | "CLOSED" | "REJECTED" | "CANCELLED";
export interface PoLine { id: string; lineNo: number; itemId: string; itemCode: string; itemName: string; qty: number; uom: string; receivedQty: number }
export interface PurchaseOrder {
  id: string; no: string; factoryId: string; supplierId: string; supplierCode: string; status: PoStatus; currency: string | null; expectedDate: string | null;
  note: string | null; createdBy: string; submittedBy: string | null; approvedBy: string | null; decidedAt: string | null; decisionNote: string | null; version: number; lines: PoLine[]; duplicate?: boolean;
}
export interface PoSummary { id: string; no: string; factoryId: string; supplierId: string; supplierCode: string; status: PoStatus; expectedDate: string | null; lineCount: number; createdAt: string }
export interface PoLineInput { itemId: string; qty: number; uom: string }
export interface PoInput { factoryId: string; supplierId: string; expectedDate?: string | null; currency?: string | null; note?: string | null; lines: PoLineInput[] }
export interface PoListParams { status?: PoStatus; factoryId?: string; supplierId?: string }

export type ReceiptStatus = "DRAFT" | "POSTED" | "CANCELLED";
export type ReceiptQcStatus = "NOT_REQUIRED" | "PENDING" | "PASSED" | "FAILED" | "CONDITIONAL";
export interface ReceiptLine {
  id?: string; lineNo: number; poLineId: string | null; itemId: string; itemCode: string; binId: string | null; lotNo: string | null; manufacturedAt: string | null; expiresAt: string | null;
  qty: number; uom: string; inventoryClass: "RAW" | "PACKAGING"; serials: string[]; lotId?: string | null; qcStatus?: ReceiptQcStatus;
}
export interface Receipt {
  id: string; no: string; factoryId: string; warehouseId: string; poId: string | null; poNo: string | null; supplierId: string; supplierCode: string; status: ReceiptStatus;
  deliveryNoteNo: string | null; createdBy: string; postedBy: string | null; postedAt: string | null; version: number; lines: ReceiptLine[]; duplicate?: boolean;
}
export interface ReceiptSummary { id: string; no: string; factoryId: string; warehouseId: string; poId: string | null; supplierId: string; supplierCode: string; status: ReceiptStatus; lineCount: number; createdAt: string }
export interface ReceiptLineInput {
  poLineId?: string | null; itemId: string; binId?: string | null; qty: number; uom: string; lotNo?: string | null; manufacturedAt?: string | null; expiresAt?: string | null;
  inventoryClass?: "RAW" | "PACKAGING"; serials?: string[];
}
export interface ReceiptInput { warehouseId: string; poId?: string | null; supplierId?: string | null; deliveryNoteNo?: string | null; lines: ReceiptLineInput[] }
export interface ReceiptListParams { status?: ReceiptStatus; warehouseId?: string; poId?: string }

/** An open purchase order as the receipt form needs it; open quantities are exact, in each item's base unit. */
export interface PoReceivingLine { id: string; lineNo: number; itemId: string; itemCode: string; itemName: string; uom: string; qty: number; openBase: number; baseUom: string }
export interface PoReceiving { id: string; no: string; factoryId: string; supplierId: string; supplierCode: string; status: string; lines: PoReceivingLine[] }

export type SupplierReturnStatus = "DRAFT" | "SUBMITTED" | "APPROVED" | "DISPATCHED" | "CLOSED" | "REJECTED" | "CANCELLED";
export type SupplierReturnDisposition = "RETURN" | "CREDIT_ONLY" | "REPLACE";
export interface SupplierReturnLine {
  id: string; lineNo: number; receiptLineId: string | null; itemId: string; itemCode: string; itemName: string;
  binId: string | null; lotId: string | null; lotNo: string | null; qty: number; uom: string;
  inventoryClass: "RAW" | "PACKAGING" | "REJECTED"; disposition: SupplierReturnDisposition; ledgerId: string | null; serials: string[];
}
export interface SupplierReturnSummary {
  id: string; no: string; factoryId: string; warehouseId: string; supplierId: string; supplierCode: string;
  ncrId: string | null; status: SupplierReturnStatus; reasonCode: string; lineCount: number; createdAt: string;
}
export interface SupplierReturn {
  id: string; no: string; factoryId: string; warehouseId: string; supplierId: string; supplierCode: string;
  goodsReceiptId: string | null; poId: string | null; ncrId: string | null; status: SupplierReturnStatus;
  reasonCode: string; note: string | null; createdBy: string; submittedBy: string | null; approvedBy: string | null;
  decidedAt: string | null; decisionNote: string | null; dispatchedBy: string | null; dispatchedAt: string | null;
  closedBy: string | null; closedAt: string | null; createdAt: string; lines: SupplierReturnLine[]; duplicate?: boolean;
}
export interface SupplierReturnLineInput {
  receiptLineId?: string | null; itemId: string; binId?: string | null; lotId?: string | null; lotNo?: string | null;
  qty: number; uom: string; inventoryClass?: "RAW" | "PACKAGING" | "REJECTED"; disposition?: SupplierReturnDisposition; serials?: string[];
}
export interface SupplierReturnInput {
  warehouseId: string; supplierId: string; goodsReceiptId?: string | null; poId?: string | null; ncrId?: string | null;
  reasonCode: string; note?: string | null; lines: SupplierReturnLineInput[];
}
