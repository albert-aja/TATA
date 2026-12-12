export type PalletStatus = "OPEN" | "CLOSED";
export interface PalletContent { itemId: string; itemCode: string; itemName: string; lotId: string | null; lotNo: string | null; inventoryClass: string; qty: number; uom: string; serials: string[] }
export interface Pallet {
  id: string; code: string; factoryId: string; warehouseId: string; binId: string | null; status: PalletStatus; labelPrintedAt: string | null;
  createdBy: string; version: number; contents: PalletContent[]; consistent: boolean; duplicate?: boolean;
}
export interface PalletSummary { id: string; code: string; factoryId: string; warehouseId: string; binId: string | null; status: PalletStatus; contentCount: number; createdAt: string }
export interface PalletListParams { warehouseId?: string; status?: PalletStatus; code?: string }
export interface PalletInput { warehouseId: string; binId?: string | null }
export interface PalletContentInput { itemId: string; lotNo?: string | null; inventoryClass?: string; qty: number; serials?: string[] }
export interface LabelLine { itemCode: string; itemName: string; lotNo: string | null; qty: number; uom: string }
export interface LabelPayload { code: string; barcodeText: string; human: string; copies: number; format: string; printedAt: string; lines: LabelLine[]; duplicate: boolean }

export type PutawayStatus = "OPEN" | "DONE" | "CANCELLED";
export interface PutawayTask {
  id: string; no: string; factoryId: string; warehouseId: string; palletId: string; palletCode: string; fromBinId: string | null; toBinId: string; status: PutawayStatus;
  createdBy: string; doneBy: string | null; doneAt: string | null; version: number; duplicate?: boolean;
}
export interface PutawaySummary { id: string; no: string; warehouseId: string; palletId: string; palletCode: string; fromBinId: string | null; toBinId: string; status: PutawayStatus; createdAt: string }
export interface PutawayListParams { status?: PutawayStatus; warehouseId?: string; palletId?: string }
