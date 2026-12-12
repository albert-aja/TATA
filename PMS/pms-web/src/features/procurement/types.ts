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
export interface ReceiptLine {
  lineNo: number; poLineId: string | null; itemId: string; itemCode: string; binId: string | null; lotNo: string | null; manufacturedAt: string | null; expiresAt: string | null;
  qty: number; uom: string; inventoryClass: "RAW" | "PACKAGING"; serials: string[];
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
