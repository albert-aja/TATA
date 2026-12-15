export interface PartnerDto {
  id: string;
  code: string;
  name: string;
  partnerType: string;
  baseUrl: string | null;
  secretRef: string;
  enabled: boolean;
  updatedAt: string | null;
}

export interface UpsertPartnerInput {
  code: string;
  name: string;
  partnerType?: string;
  baseUrl?: string;
  secretRef: string;
  enabled: boolean;
}

export interface OutboxEventDto {
  id: string;
  eventId: string;
  partnerCode: string;
  eventType: string;
  eventVersion: number;
  aggregateType: string;
  aggregateId: string;
  status: string;
  attempts: number;
  nextAttemptAt: string | null;
  lastError: string | null;
  sentAt: string | null;
  createdAt: string;
}

export interface ProductLinkDto {
  id: string;
  status: string;
  validFrom: string | null;
  validTo: string | null;
  producerSystem: string;
  producerFactoryRef: string | null;
  producerItemCode: string;
  producerGtin: string | null;
  productVariantId: string;
  variantSku: string;
  variantName: string;
  storeId: string | null;
  storeCode: string | null;
  qtyNumerator: number;
  qtyDenominator: number;
  serialRequired: boolean;
  lotRequired: boolean;
  priority: number;
  updatedAt: string | null;
}

export interface CreateProductLinkInput {
  producerFactoryRef?: string;
  producerItemCode: string;
  producerGtin?: string;
  productVariantId: string;
  storeId?: string;
  qtyNumerator: number;
  qtyDenominator: number;
  serialRequired: boolean;
  lotRequired: boolean;
  priority: number;
}

export interface LocationLinkDto {
  id: string;
  status: string;
  producerSystem: string;
  shipToCode: string;
  factoryRef: string | null;
  storeId: string;
  storeCode: string;
  storeName: string;
  updatedAt: string | null;
}

export interface CreateLocationLinkInput {
  shipToCode: string;
  factoryRef?: string;
  storeId: string;
}

export interface InboundShipmentSummaryDto {
  id: string;
  externalShipmentId: string;
  externalShipmentNo: string;
  partnerCode: string;
  factoryRef: string | null;
  shipToCode: string;
  shipToName: string | null;
  storeId: string | null;
  storeCode: string | null;
  storeName: string | null;
  status: string;
  discrepancyFlag: string;
  transferType: string;
  fromLegalEntityRef: string | null;
  toLegalEntityRef: string | null;
  intercompanyAcknowledged: boolean;
  dispatchedAt: string | null;
  externalReceiptNo: string | null;
  receivedAt: string | null;
  lineCount: number;
  unmappedLineCount: number;
}

export interface InboundShipmentLineDetailDto {
  id: string;
  externalLineId: string;
  lineNo: number;
  pmsItemCode: string;
  gtin: string | null;
  lotNo: string | null;
  manufacturedAt: string | null;
  expiresAt: string | null;
  palletCode: string | null;
  baseUom: string;
  baseQty: number;
  unitsPerBaseUom: number;
  qtyExpected: number;
  qtyReceived: number;
  qtyRejected: number;
  varianceReason: string | null;
  productVariantId: string | null;
  variantSku: string | null;
  variantName: string | null;
  productLinkId: string | null;
  serialRequired: boolean;
  status: string;
  expectedSerials: string[];
}

export interface InboundShipmentDetailDto {
  summary: InboundShipmentSummaryDto;
  carrierRef: string | null;
  vehicleRef: string | null;
  correlationId: string | null;
  notes: string | null;
  lines: InboundShipmentLineDetailDto[];
}

export interface ReceiveInboundLineInput {
  lineId: string;
  qtyReceived: number;
  qtyRejected: number;
  varianceReason?: string;
  serialsReceived?: string[];
}

export interface ReceiveInboundShipmentInput {
  intercompanyAcknowledged: boolean;
  notes?: string;
  lines: ReceiveInboundLineInput[];
}
