export type CostLifecycleStatus = "DRAFT" | "SUBMITTED" | "APPROVED" | "EFFECTIVE" | "SUPERSEDED";
export type CostRateType = "LABOR" | "MACHINE";
export type OverheadAllocationBasis =
  | "LABOR_HOURS"
  | "MACHINE_HOURS"
  | "PRODUCTION_QTY"
  | "DIRECT_LABOR_COST"
  | "DIRECT_MATERIAL_COST";
export type StandardRevisionKind = "REVISION" | "CORRECTION";
export type CostingBasis = "MANUFACTURED" | "ASSEMBLED";
export type CostElementType = "MATERIAL" | "LABOR" | "MACHINE" | "OVERHEAD";
export type CostPriceSource =
  | "MOVING_AVG"
  | "LAST_PURCHASE"
  | "MANUAL"
  | "RATE"
  | "OVERHEAD_RULE"
  | "COMPONENT_STANDARD";

export interface LifecycleHistoryEntry {
  id: string;
  entityType: string;
  entityId: string;
  fromStatus?: CostLifecycleStatus | null;
  toStatus: CostLifecycleStatus;
  actor?: string | null;
  at: string;
  reason?: string | null;
}

export interface CostRate {
  id: string;
  factoryId: string;
  legalEntityId: string;
  rateType: CostRateType;
  workstationId?: string | null;
  workstationCode?: string | null;
  ratePerHour: number;
  currency: string;
  effectiveFrom: string;
  status: CostLifecycleStatus;
  contentHash?: string | null;
  preparedBy?: string | null;
  submittedAt?: string | null;
  approvedBy?: string | null;
  approvedAt?: string | null;
  rejectionReason?: string | null;
  version: number;
}

export interface CostRateCreateInput {
  factoryId: string;
  rateType: CostRateType;
  workstationId?: string | null;
  ratePerHour: number;
  currency?: string;
  effectiveFrom: string;
}

export interface CostRateUpdateInput {
  ratePerHour: number;
  currency?: string;
  effectiveFrom: string;
}

export interface OverheadPool {
  id: string;
  factoryId: string;
  legalEntityId: string;
  code: string;
  name: string;
  active: boolean;
  version: number;
}

export interface OverheadRule {
  id: string;
  poolId: string;
  factoryId: string;
  poolCode: string;
  poolName: string;
  ruleNo: number;
  allocationBasis: OverheadAllocationBasis;
  ratePerBasisUnit: number;
  currency: string;
  effectiveFrom: string;
  status: CostLifecycleStatus;
  contentHash?: string | null;
  preparedBy?: string | null;
  submittedAt?: string | null;
  approvedBy?: string | null;
  approvedAt?: string | null;
  rejectionReason?: string | null;
  version: number;
}

export interface OverheadRuleInput {
  allocationBasis: OverheadAllocationBasis;
  ratePerBasisUnit: number;
  currency?: string;
  effectiveFrom: string;
}

export interface StandardCostElementInput {
  costElement: CostElementType;
  componentItemId?: string | null;
  rtgOperationRef?: string | null;
  costRateId?: string | null;
  overheadAllocationRuleId?: string | null;
  qtyPerBase: number;
  unitPriceOrRate: number;
  priceSource: CostPriceSource;
}

export interface StandardCostElement {
  id: string;
  lineNo: number;
  costElement: CostElementType;
  componentItemId?: string | null;
  componentItemCode?: string | null;
  componentItemName?: string | null;
  rtgOperationRef?: string | null;
  costRateId?: string | null;
  overheadAllocationRuleId?: string | null;
  qtyPerBase: number;
  unitPriceOrRate: number;
  priceSource: CostPriceSource;
  amountPerBaseUom: number;
}

export interface StandardCostSummary {
  revisionId: string;
  seriesId: string;
  factoryId: string;
  legalEntityId: string;
  itemId: string;
  itemCode?: string | null;
  itemName?: string | null;
  baseUom: string;
  currency: string;
  revisionNo: number;
  status: CostLifecycleStatus;
  kind: StandardRevisionKind;
  costingBasis: CostingBasis;
  correctsRevisionId?: string | null;
  reason?: string | null;
  effectiveFrom: string;
  lotSizeBasis: number;
  totalPerBaseUom: number;
  contentHash?: string | null;
  preparedBy?: string | null;
  submittedAt?: string | null;
  approvedBy?: string | null;
  approvedAt?: string | null;
  publishedAt?: string | null;
  rejectionReason?: string | null;
  version: number;
}

export interface StandardCostDetail extends StandardCostSummary {
  bomVersionId?: string | null;
  routingVersionId?: string | null;
  reportingCurrency?: string | null;
  reportingAmount?: number | null;
  fxRateRef?: string | null;
  elements: StandardCostElement[];
  history: LifecycleHistoryEntry[];
}

export interface StandardCostCreateInput {
  factoryId: string;
  itemId: string;
  effectiveFrom: string;
  kind?: StandardRevisionKind;
  costingBasis?: CostingBasis;
  correctsRevisionId?: string | null;
  reason?: string | null;
  lotSizeBasis?: number;
  currency?: string;
  elements: StandardCostElementInput[];
}

export interface StandardCostRollupInput {
  factoryId: string;
  itemId: string;
  effectiveFrom: string;
  costingBasis?: CostingBasis;
  lotSizeBasis: number;
  currency?: string;
  componentPrices?: Record<string, { unitPrice: number; priceSource?: CostPriceSource }>;
  reason?: string | null;
}

export interface StandardCostUpdateInput {
  effectiveFrom: string;
  costingBasis?: CostingBasis;
  lotSizeBasis?: number;
  reason?: string | null;
  elements: StandardCostElementInput[];
}

export type ActualCostElement = "MATERIAL" | "LABOR" | "MACHINE" | "OVERHEAD" | "SCRAP";
export type ProductionCostScope = "LOT" | "UNIT";
export type ProductionCostStatus = "PROVISIONAL" | "FINAL" | "SUPERSEDED";
export type CompletenessComponent =
  | "MATERIAL_RECONCILED"
  | "LABOR_POSTED"
  | "MACHINE_POSTED"
  | "OVERHEAD_ALLOCATED"
  | "SCRAP_RECORDED";
export type CompletenessState = "PENDING" | "COMPLETE" | "WAIVED";
export type CostAdjustmentStatus = "DRAFT" | "SUBMITTED" | "APPROVED" | "REJECTED";
export type VarianceType =
  | "MATERIAL_PRICE"
  | "MATERIAL_USAGE"
  | "LABOR_RATE"
  | "LABOR_EFFICIENCY"
  | "OVERHEAD_SPENDING"
  | "OVERHEAD_VOLUME"
  | "SCRAP";

export interface ProductionCostElement {
  id: string;
  costElement: ActualCostElement;
  amountTotal: number;
  amountPerBaseUom: number;
  costRateId?: string | null;
  overheadAllocationRuleId?: string | null;
}

export interface ProductionCostUnit {
  id: string;
  serialNo: string;
  unitCost: number;
}

export interface ProductionCostCompleteness {
  id: string;
  component: CompletenessComponent;
  state: CompletenessState;
  waivedBy?: string | null;
  waiveReason?: string | null;
  checkedAt: string;
}

export interface ProductionVariance {
  id: string;
  productionCostId: string;
  standardRevisionId: string;
  costElement: ActualCostElement;
  varianceType: VarianceType;
  standardAmount: number;
  actualAmount: number;
  varianceAmount: number;
  favourable: boolean;
}

export interface ProductionCostSummary {
  id: string;
  woId: string;
  woNo: string;
  factoryId: string;
  legalEntityId: string;
  itemId: string;
  itemCode?: string | null;
  itemName?: string | null;
  lotId?: string | null;
  lotNo?: string | null;
  scope: ProductionCostScope;
  qtyGood: number;
  baseUom: string;
  currency: string;
  standardRevisionId?: string | null;
  costVersion: number;
  status: ProductionCostStatus;
  supersedesId?: string | null;
  adjustmentId?: string | null;
  totalAmount: number;
  costPerBaseUom: number;
  finalizedAt?: string | null;
  publishedAt?: string | null;
}

export interface ProductionCostDetail extends ProductionCostSummary {
  reportingCurrency?: string | null;
  reportingAmount?: number | null;
  fxRateRef?: string | null;
  contentHash?: string | null;
  manufacturedAt?: string | null;
  finalizedBy?: string | null;
  elements: ProductionCostElement[];
  units: ProductionCostUnit[];
  completeness: ProductionCostCompleteness[];
  variances: ProductionVariance[];
}

export interface CostAdjustment {
  id: string;
  productionCostId: string;
  factoryId: string;
  status: CostAdjustmentStatus;
  reasonCode: string;
  reasonText: string;
  elementDeltas: Record<string, number>;
  preparedBy?: string | null;
  submittedAt?: string | null;
  approvedBy?: string | null;
  approvedAt?: string | null;
  rejectionReason?: string | null;
  resultingProductionCostId?: string | null;
  resultingCostVersion?: number | null;
}

export interface VarianceReport {
  totalStandardAmount: number;
  totalActualAmount: number;
  totalVarianceAmount: number;
  rows: ProductionVariance[];
}
