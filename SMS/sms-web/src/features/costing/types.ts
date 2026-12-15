export interface CostSnapshotElementDto {
  element: string;
  amountPerBaseUom: number;
}

export interface CostSnapshotDto {
  id: string;
  eventId: string;
  sourceCostRef: string;
  costVersion: number;
  costType: string;
  recordKind: string;
  scope: string;
  legalEntityRef: string | null;
  factoryRef: string | null;
  pmsItemCode: string | null;
  gtin: string | null;
  lotNo: string | null;
  serialNo: string | null;
  baseUom: string;
  currency: string;
  costPerBaseUom: number;
  effectiveFrom: string | null;
  contentHash: string;
  publishedAt: string;
  elements: CostSnapshotElementDto[];
}

export interface CostReconciliationAlertDto {
  id: string;
  partnerCode: string | null;
  sourceCostRef: string | null;
  costVersion: number | null;
  factoryRef: string | null;
  alertType: string;
  details: string | null;
  status: string;
  detectedAt: string;
}

export interface OpeningCostEntryDto {
  id: string;
  stockUnitId: string | null;
  factoryRef: string | null;
  pmsItemCode: string | null;
  lotNo: string | null;
  productVariantId: string;
  variantSku: string;
  qty: number;
  amountPerUnit: number;
  currency: string;
  costOrigin: string;
  costStatus: string;
  estimateBasis: string | null;
  asOf: string;
  evidenceRef: string | null;
  reason: string;
  state: string;
}

export interface PurchaseCostReferenceDto {
  id: string;
  productVariantId: string;
  variantSku: string;
  supplierId: string | null;
  unitCost: number;
  currency: string;
  effectiveFrom: string;
  source: string;
  sourceRef: string | null;
  status: string;
  contentHash: string;
}

export interface MarginRecordDto {
  id: string;
  stockUnitId: string;
  salesOrderItemId: string;
  storeId: string;
  storeCode: string;
  recordedAt: string;
  recognitionEvent: string;
  costOrigin: string;
  costType: string;
  costStatus: string;
  estimateBasis: string | null;
  costSnapshotVersion: number | null;
  costAmount: number | null;
  costCurrency: string | null;
  grossPrice: number;
  financingComponent: number;
  netPrice: number;
  priceCurrency: string;
  grossMarginAmount: number | null;
  grossMarginPct: number | null;
  markupPct: number | null;
  supersedesId: string | null;
  adjustmentReason: string | null;
}

export interface ProfitabilityReportDto {
  viewMode: string;
  totalUnits: number;
  knownCostUnits: number;
  estimatedCostUnits: number;
  uncostedUnits: number;
  totalNetRevenueKnown: number;
  totalCostKnown: number;
  totalGrossMarginKnown: number;
  knownMarginPct: number | null;
  totalIndicativeMargin: number;
}

export interface MarginThresholdBandDto {
  id: string;
  bandNo: number;
  lowerPct: number | null;
  upperPct: number | null;
  action: string;
  workflowCode: string | null;
}

export interface MarginThresholdPolicyDto {
  id: string;
  name: string;
  scopeType: string;
  scopeRef: string | null;
  costOrigin: string;
  metric: string;
  onUnknownCost: string;
  effectiveFrom: string;
  status: string;
  version: number;
  precedence: number;
  bands: MarginThresholdBandDto[];
}
