export type TransferType = "INTERNAL_SAME_ENTITY" | "INTERCOMPANY" | "EXTERNAL_SALE";
export type ShipToPartyType = "CUSTOMER" | "STORE" | "WAREHOUSE" | "OTHER";
export type ShipmentStatus =
  | "DRAFT"
  | "PICKED"
  | "STAGED"
  | "LOADED"
  | "DISPATCHED"
  | "RECEIVED_PARTIAL"
  | "RECEIVED_FULL"
  | "CLOSED"
  | "CANCELLED";

export interface ShipToParty {
  id: string;
  type: ShipToPartyType;
  code: string;
  name: string;
  address?: string | null;
  legalEntityRef?: string | null;
  externalRef?: string | null;
  integrationPartnerId?: string | null;
  active: boolean;
}

export interface ShipToPartyInput {
  type: ShipToPartyType;
  code: string;
  name: string;
  address?: string | null;
  legalEntityRef?: string | null;
  externalRef?: string | null;
}

export interface ShipmentPallet {
  id: string;
  palletId: string;
  palletCode: string;
  palletStatus: string;
  loadedAt?: string | null;
  loadedBy?: string | null;
}

export interface ShipmentLine {
  id: string;
  lineNo: number;
  shipmentPalletId?: string | null;
  itemId: string;
  itemCode: string;
  itemName: string;
  binId?: string | null;
  lotId?: string | null;
  lotNo?: string | null;
  manufacturedAt?: string | null;
  expiresAt?: string | null;
  inventoryClass: string;
  qty: number;
  uom: string;
  qtyBase: number;
  baseUom: string;
  receivedQtyBase: number;
  serials: string[];
}

export interface ShipmentSummary {
  id: string;
  no: string;
  factoryId: string;
  warehouseId: string;
  shipToPartyId: string;
  shipToCode: string;
  shipToName: string;
  shipToType: ShipToPartyType;
  transferType: TransferType;
  fromLegalEntityRef: string;
  toLegalEntityRef?: string | null;
  status: ShipmentStatus;
  carrierRef?: string | null;
  vehicleRef?: string | null;
  dispatchedAt?: string | null;
  intercompanyAckAt?: string | null;
  closedAt?: string | null;
  duplicate?: boolean;
}

export interface ShipmentDetail extends ShipmentSummary {
  transferTypeOverriddenBy?: string | null;
  transferTypeOverrideReason?: string | null;
  fromLegalEntityId: string;
  note?: string | null;
  correlationId: string;
  dispatchedBy?: string | null;
  intercompanyAckBy?: string | null;
  intercompanyAckNote?: string | null;
  closedBy?: string | null;
  pallets: ShipmentPallet[];
  lines: ShipmentLine[];
}

export interface ShipmentCreateInput {
  warehouseId: string;
  shipToPartyId: string;
  carrierRef?: string | null;
  vehicleRef?: string | null;
  note?: string | null;
  palletIds?: string[];
  lines?: Array<{
    itemId: string;
    binId?: string | null;
    lotId?: string | null;
    inventoryClass?: string;
    qty: number;
    uom: string;
    serials?: string[];
  }>;
}
