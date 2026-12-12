export type RoutingVersionStatus = "DRAFT" | "IN_REVIEW" | "APPROVED" | "SUPERSEDED" | "RETIRED";

export interface RoutingSummary {
  id: string; itemId: string; itemCode: string; itemName: string; status: string;
  currentVersionNo: number | null; openVersionNo: number | null; openVersionStatus: RoutingVersionStatus | null;
}
export interface RoutingVersionSummary {
  id: string; versionNo: number; status: RoutingVersionStatus; createdBy: string; createdAt: string; decidedAt: string | null; changeNote: string | null;
}
export interface Routing {
  id: string; itemId: string; itemCode: string; itemName: string; status: string; currentVersionId: string | null; currentVersionNo: number | null;
  versions: RoutingVersionSummary[];
}
export interface Assignment { factoryId: string; workstationId: string; workstationCode: string | null }
export interface Operation {
  seq: number; name: string; workstationType: string; setupMin: number; runMinPerUnit: number; qcRequired: boolean; description: string | null; assignments: Assignment[];
}
export interface RoutingVersion {
  id: string; routingId: string; versionNo: number; status: RoutingVersionStatus; changeNote: string | null; createdBy: string; submittedBy: string | null;
  approvedBy: string | null; decidedAt: string | null; decisionNote: string | null; version: number; operations: Operation[];
}
export interface OperationInput { seq: number; name: string; workstationType: string; setupMin?: number; runMinPerUnit?: number; qcRequired?: boolean; description?: string }
export interface RoutingContentInput { changeNote?: string; operations: OperationInput[]; version?: number }
export interface WorkstationRow { id: string; factoryId: string; code: string; name: string; type: string | null; active: boolean }
export interface RoutingListParams { q?: string }
