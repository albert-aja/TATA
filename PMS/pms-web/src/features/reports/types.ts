export interface ReportFilterParams {
  factoryId?: string;
  from?: string;
  to?: string;
  inventoryClass?: string;
}

export interface InventorySummaryRow {
  factoryId: string;
  itemId: string;
  itemCode: string;
  itemName: string;
  baseUom: string;
  inventoryClass: string;
  onHandBase: number;
  reservedBase: number;
  availableBase: number;
  quarantinedBase: number;
  expiredBase: number;
  lotCount: number;
}

export interface InventoryReport {
  factoryId: string | null;
  totalOnHandBase: number;
  totalReservedBase: number;
  totalAvailableBase: number;
  totalQuarantinedBase: number;
  totalExpiredBase: number;
  rows: InventorySummaryRow[];
}

export interface DispatchBreakdownRow {
  transferType: string;
  status: string;
  shipmentCount: number;
  dispatchedQtyBase: number;
  receivedQtyBase: number;
}

export interface DispatchReport {
  factoryId: string | null;
  from: string;
  to: string;
  totalShipments: number;
  dispatchedShipments: number;
  closedShipments: number;
  totalPallets: number;
  totalDispatchedQtyBase: number;
  totalReceivedQtyBase: number;
  breakdown: DispatchBreakdownRow[];
}

export interface ItemYieldRow {
  itemId: string;
  itemCode: string;
  itemName: string;
  outputQtyBase: number;
  scrapQtyBase: number;
  yieldPct: number | null;
}

export interface ProductionReport {
  factoryId: string | null;
  from: string;
  to: string;
  activeWorkOrders: number;
  openWipQtyBase: number;
  totalOutputQtyBase: number;
  totalScrapQtyBase: number;
  overallYieldPct: number | null;
  completedOnTimeCount: number;
  completedLateCount: number;
  completedUnscheduledCount: number;
  onTimePct: number | null;
  itemYields: ItemYieldRow[];
}

export interface WorkstationOeeRow {
  workstationId: string;
  workstationCode: string;
  workstationName: string;
  workstationType: string;
  plannedShiftMinutes: number;
  unplannedDowntimeMinutes: number;
  plannedDowntimeMinutes: number;
  goodQtyBase: number;
  defectQtyBase: number;
  dataStatus: "COMPUTED" | "INSUFFICIENT_DATA";
  insufficientReason: string | null;
  availabilityPct: number | null;
  performancePct: number | null;
  qualityPct: number | null;
  oeePct: number | null;
}

export interface OeeReport {
  factoryId: string | null;
  from: string;
  to: string;
  computedWorkstations: number;
  insufficientDataWorkstations: number;
  workstations: WorkstationOeeRow[];
}

export interface InspectionTypeBreakdown {
  inspectionType: string;
  total: number;
  passed: number;
  failed: number;
  conditional: number;
  open: number;
  passRatePct: number | null;
}

export interface TopDefectRow {
  defectCodeId: string;
  code: string;
  name: string;
  category: string;
  occurrences: number;
  totalQty: number;
}

export interface QcReport {
  factoryId: string | null;
  from: string;
  to: string;
  totalInspections: number;
  passedInspections: number;
  failedInspections: number;
  conditionalInspections: number;
  openInspections: number;
  overallPassRatePct: number | null;
  openNcrCount: number;
  openRecallCount: number;
  byType: InspectionTypeBreakdown[];
  topDefects: TopDefectRow[];
}

export interface CostVarianceRow {
  id: string;
  productionCostId: string;
  standardRevisionId: string | null;
  costElement: string;
  varianceType: string;
  standardAmount: number;
  actualAmount: number;
  varianceAmount: number;
  favourable: boolean;
}

export interface CostVarianceReport {
  totalStandardAmount: number;
  totalActualAmount: number;
  totalVarianceAmount: number;
  rows: CostVarianceRow[];
}
