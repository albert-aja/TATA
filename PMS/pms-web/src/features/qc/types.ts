export type QcPlanType = "INCOMING" | "IN_PROCESS" | "FINAL";
export type QcPlanStatus = "DRAFT" | "ACTIVE" | "ARCHIVED";
export type QcCheckType = "PASS_FAIL" | "NUMERIC" | "TEXT" | "PHOTO";
export type QcResultValue = "PASS" | "FAIL" | "NA";
export type QcSeverity = "MINOR" | "MAJOR" | "CRITICAL";
export type QcInspectionStatus = "OPEN" | "PASSED" | "FAILED" | "CONDITIONAL";
export type QcSubjectType = "RECEIPT_LINE" | "WO_OPERATION" | "WO_OUTPUT" | "PALLET" | "LOT";

export interface DefectCode {
  id: string;
  code: string;
  name: string;
  category: string;
  defaultSeverity: QcSeverity;
  active: boolean;
}

export interface DefectCodeCreateInput {
  code: string;
  name: string;
  category: string;
  defaultSeverity: QcSeverity;
}

export interface DefectCodeUpdateInput {
  name: string;
  category: string;
  defaultSeverity: QcSeverity;
  active: boolean;
}

export interface ChecklistItemInput {
  seq: number;
  description: string;
  checkType: QcCheckType;
  specMin?: number | null;
  specMax?: number | null;
  uom?: string | null;
  critical: boolean;
  required: boolean;
}

export interface ChecklistItem extends ChecklistItemInput {
  id: string;
}

export interface InspectionPlanSummary {
  id: string;
  code: string;
  name: string;
  appliesTo: QcPlanType;
  itemId: string | null;
  itemCode: string | null;
  categoryId: string | null;
  categoryCode: string | null;
  planVersion: number;
  status: QcPlanStatus;
  itemCount: number;
  updatedAt: string;
}

export interface InspectionPlanDetail {
  id: string;
  code: string;
  name: string;
  appliesTo: QcPlanType;
  itemId: string | null;
  itemCode: string | null;
  itemName: string | null;
  categoryId: string | null;
  categoryCode: string | null;
  categoryName: string | null;
  samplingRule: Record<string, unknown>;
  planVersion: number;
  status: QcPlanStatus;
  description: string | null;
  version: number;
  checklistItems: ChecklistItem[];
}

export interface InspectionPlanCreateInput {
  code: string;
  name: string;
  appliesTo: QcPlanType;
  itemId?: string | null;
  categoryId?: string | null;
  description?: string | null;
  checklistItems: ChecklistItemInput[];
}

export interface InspectionChecklistEntry {
  checklistItemId: string;
  seq: number;
  description: string;
  checkType: QcCheckType;
  specMin: number | null;
  specMax: number | null;
  uom: string | null;
  critical: boolean;
  required: boolean;
  resultId: string | null;
  valueText: string | null;
  valueNumeric: number | null;
  result: QcResultValue | null;
  note: string | null;
  recordedBy: string | null;
  recordedAt: string | null;
}

export interface QcDefect {
  id: string;
  defectCodeId: string;
  defectCode: string;
  defectName: string;
  qty: number;
  severity: QcSeverity;
  note: string | null;
  recordedBy: string | null;
  recordedAt: string;
}

export interface QcAttachment {
  id: string;
  ownerType: string;
  ownerId: string;
  fileName: string;
  contentType: string;
  sizeBytes: number;
  sha256: string;
  capturedAt: string;
  capturedBy: string | null;
}

export interface InspectionSummary {
  id: string;
  no: string;
  factoryId: string;
  inspectionType: QcPlanType;
  subjectType: QcSubjectType;
  subjectId: string;
  itemId: string;
  itemCode: string;
  itemName: string;
  lotId: string | null;
  lotNo: string | null;
  status: QcInspectionStatus;
  planCode: string;
  planVersion: number;
  startedAt: string;
  completedAt: string | null;
}

export interface InspectionDetail {
  id: string;
  no: string;
  factoryId: string;
  planId: string;
  planCode: string;
  planVersion: number;
  inspectionType: QcPlanType;
  subjectType: QcSubjectType;
  subjectId: string;
  itemId: string;
  itemCode: string;
  itemName: string;
  lotId: string | null;
  lotNo: string | null;
  lotStatus: string | null;
  lotExpiresAt: string | null;
  sampleQty: number | null;
  uom: string | null;
  status: QcInspectionStatus;
  inspectorId: string | null;
  startedAt: string;
  completedAt: string | null;
  decisionNote: string | null;
  duplicate?: boolean;
  checklist: InspectionChecklistEntry[];
  defects: QcDefect[];
  attachments: QcAttachment[];
}

export interface InspectionCreateInput {
  factoryId: string;
  inspectionType: QcPlanType;
  planId?: string | null;
  subjectType: QcSubjectType;
  subjectId: string;
  itemId: string;
  lotId?: string | null;
  lotNo?: string | null;
  sampleQty?: number | null;
  uom?: string | null;
}

export interface InspectionResultUpsertItem {
  checklistItemId: string;
  valueText?: string | null;
  valueNumeric?: number | null;
  result?: QcResultValue | null;
  note?: string | null;
}

export interface DefectCreateInput {
  defectCodeId: string;
  qty: number;
  severity?: QcSeverity;
  note?: string | null;
}

export interface InspectionCompleteInput {
  outcome: "PASSED" | "FAILED" | "CONDITIONAL";
  decisionNote?: string | null;
  keepQuarantined?: boolean;
  extendExpiresAt?: string | null;
}

// ------------------------------------------------------------ NCR & Rework
export type NcrDisposition = "REWORK" | "SCRAP" | "USE_AS_IS" | "RETURN_TO_SUPPLIER";
export type NcrStatus = "OPEN" | "SUBMITTED" | "APPROVED" | "CLOSED" | "CANCELLED";
export type ReworkStatus = "OPEN" | "IN_PROGRESS" | "COMPLETED" | "CANCELLED";

export interface ReworkRequest {
  id: string;
  no: string;
  ncrId: string;
  ncrNo: string;
  factoryId: string;
  woId: string | null;
  itemId: string;
  itemCode: string;
  itemName: string;
  lotId: string | null;
  lotNo: string | null;
  qty: number;
  uom: string;
  instructions: string | null;
  status: ReworkStatus;
  startedAt: string | null;
  completedAt: string | null;
  completionNote: string | null;
  createdAt: string;
}

export interface NcrSummary {
  id: string;
  no: string;
  factoryId: string;
  inspectionId: string | null;
  itemId: string;
  itemCode: string;
  itemName: string;
  lotId: string | null;
  lotNo: string | null;
  qty: number;
  uom: string;
  title: string;
  disposition: NcrDisposition;
  status: NcrStatus;
  createdAt: string;
}

export interface NcrDetail {
  id: string;
  no: string;
  factoryId: string;
  inspectionId: string | null;
  itemId: string;
  itemCode: string;
  itemName: string;
  lotId: string | null;
  lotNo: string | null;
  lotStatus: string | null;
  qty: number;
  uom: string;
  title: string;
  description: string | null;
  disposition: NcrDisposition;
  status: NcrStatus;
  createdBy: string | null;
  submittedBy: string | null;
  submittedAt: string | null;
  approvedBy: string | null;
  decidedAt: string | null;
  decisionNote: string | null;
  closedBy: string | null;
  closedAt: string | null;
  closureNote: string | null;
  createdAt: string;
  reworks: ReworkRequest[];
  attachments: QcAttachment[];
}

export interface NcrCreateInput {
  factoryId: string;
  inspectionId?: string | null;
  itemId: string;
  lotId?: string | null;
  lotNo?: string | null;
  qty: number;
  uom?: string | null;
  title: string;
  description?: string | null;
  disposition: NcrDisposition;
}

// ------------------------------------------------------------ Recall
export type RecallStatus = "OPEN" | "ACTION_IN_PROGRESS" | "CLOSED";
export type RecallSubjectType = "LOT" | "SERIAL" | "PALLET";
export type RecallFindingStatus = "FOUND" | "QUARANTINED" | "RETURNED" | "REPLACED" | "DISPOSED";

export interface RecallSubject {
  id: string;
  subjectType: RecallSubjectType;
  subjectId: string;
  subjectRef: string | null;
}

export interface RecallFinding {
  id: string;
  factoryId: string;
  locationType: string;
  locationId: string;
  locationRef: string | null;
  itemId: string;
  itemCode: string;
  itemName: string;
  lotId: string | null;
  lotNo: string | null;
  qty: number;
  status: RecallFindingStatus;
  actionDocType: string | null;
  actionDocId: string | null;
  note: string | null;
  updatedAt: string;
}

export interface RecallLogEntry {
  id: string;
  at: string;
  actorId: string | null;
  event: string;
  note: string | null;
}

export interface RecallSummary {
  id: string;
  no: string;
  factoryId: string | null;
  status: RecallStatus;
  severity: QcSeverity;
  reason: string;
  openedAt: string;
  closedAt: string | null;
  subjectCount: number;
  findingCount: number;
}

export interface RecallDetail {
  id: string;
  no: string;
  factoryId: string | null;
  status: RecallStatus;
  severity: QcSeverity;
  reason: string;
  scopeDescription: string | null;
  openedBy: string | null;
  openedAt: string;
  closedBy: string | null;
  closedAt: string | null;
  closureNote: string | null;
  subjects: RecallSubject[];
  findings: RecallFinding[];
  logs: RecallLogEntry[];
}

export interface RecallCreateInput {
  factoryId?: string | null;
  severity: QcSeverity;
  reason: string;
  scopeDescription?: string | null;
  runTrace?: boolean;
  subjects?: { subjectType: RecallSubjectType; subjectId: string }[];
}
