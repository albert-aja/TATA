export const PLAN_STATUSES = ["DRAFT", "CONFIRMED", "CLOSED", "CANCELLED"] as const;
export type PlanStatus = (typeof PLAN_STATUSES)[number];

export const PLAN_LINE_SOURCES = ["MANUAL", "DEMAND"] as const;
export type PlanLineSource = (typeof PLAN_LINE_SOURCES)[number];

export interface PlanLineInput {
  itemId: string;
  plannedQty: number;
  uom: string;
  dueDate: string;
  priority?: number;
  source?: PlanLineSource;
  sourceRef?: string;
  outputWarehouseId?: string;
  notes?: string;
}

export interface ProductionPlanRequest {
  factoryId: string;
  name: string;
  periodFrom: string;
  periodTo: string;
  notes?: string;
  lines: PlanLineInput[];
  version?: number;
}

export interface GenerateWorkOrdersRequest {
  lineIds?: string[];
  defaultPlannedStart?: string;
}

export interface RescheduleWorkOrderRequest {
  plannedStart: string | null;
  plannedEnd: string | null;
  priority?: number;
  version: number;
}

export interface PlanLineWorkOrderRef {
  id: string;
  no: string;
  status: string;
  plannedQty: number;
  plannedBaseQty: number;
  uom: string;
  plannedStart: string | null;
  plannedEnd: string | null;
  priority: number;
}

export interface PlanLine {
  id: string;
  lineNo: number;
  itemId: string;
  itemCode: string;
  itemName: string;
  baseUom: string;
  plannedQty: number;
  uom: string;
  plannedBaseQty: number;
  dueDate: string;
  priority: number;
  source: PlanLineSource;
  sourceRef: string | null;
  outputWarehouseId: string | null;
  notes: string | null;
  fgAvailableBaseQty: number;
  convertedBaseQty: number;
  remainingBaseQty: number;
  workOrders: PlanLineWorkOrderRef[];
}

export interface ComponentReadinessRow {
  componentItemId: string;
  componentCode: string;
  componentName: string;
  baseUom: string;
  grossRequiredBaseQty: number;
  onHandBaseQty: number;
  reservedBaseQty: number;
  availableBaseQty: number;
  shortageBaseQty: number;
}

export interface PlanReadiness {
  planId: string;
  planNo: string;
  status: PlanStatus;
  ready: boolean;
  missingBomItemCodes: string[];
  components: ComponentReadinessRow[];
}

export interface ProductionPlanSummary {
  id: string;
  no: string;
  factoryId: string;
  name: string;
  periodFrom: string;
  periodTo: string;
  status: PlanStatus;
  lineCount: number;
  createdAt: string;
}

export interface ProductionPlan {
  id: string;
  no: string;
  factoryId: string;
  name: string;
  periodFrom: string;
  periodTo: string;
  status: PlanStatus;
  notes: string | null;
  confirmedBy: string | null;
  confirmedAt: string | null;
  closedBy: string | null;
  closedAt: string | null;
  statusReason: string | null;
  createdBy: string | null;
  createdAt: string;
  version: number;
  lines: PlanLine[];
}

export interface GenerateWorkOrdersResult {
  plan: ProductionPlan;
  createdWorkOrders: Array<{
    id: string;
    no: string;
    itemCode: string;
    itemName: string;
    plannedQty: number;
    uom: string;
    status: string;
  }>;
}

export interface ScheduledOperationItem {
  seq: number;
  name: string;
  workstationType: string;
  workstationId: string | null;
  workstationCode: string | null;
  status: string;
  plannedMinutes: number;
}

export interface ScheduledWorkOrderItem {
  id: string;
  no: string;
  itemId: string;
  itemCode: string;
  itemName: string;
  plannedQty: number;
  uom: string;
  status: string;
  plannedStart: string | null;
  plannedEnd: string | null;
  priority: number;
  version: number;
  totalPlannedMinutes: number;
  operations: ScheduledOperationItem[];
}

export interface WorkstationLoadSummary {
  workstationId: string;
  workstationCode: string;
  workstationName: string;
  workstationType: string;
  operationCount: number;
  scheduledMinutes: number;
  availableShiftMinutes: number;
  utilizationPct: number | null;
  overloaded: boolean;
}

export interface ScheduleView {
  factoryId: string;
  from: string;
  to: string;
  workstationLoads: WorkstationLoadSummary[];
  workOrders: ScheduledWorkOrderItem[];
}

export interface PlanListParams {
  factoryId?: string;
  status?: PlanStatus;
  from?: string;
  to?: string;
  page?: number;
  size?: number;
}

export interface ScheduleParams {
  factoryId: string;
  from?: string;
  to?: string;
  workstationId?: string;
}
