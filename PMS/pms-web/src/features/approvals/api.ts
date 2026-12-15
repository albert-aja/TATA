import { apiClient } from "../../lib/apiClient";

export interface ApprovalRequestSummary {
  id: string;
  policyId: string;
  policyVersion: number;
  docType: string;
  docId: string;
  docNo: string;
  factoryId: string | null;
  warehouseId: string | null;
  requestedBy: string;
  requestedAt: string;
  status: "PENDING" | "APPROVED" | "REJECTED" | "CANCELLED" | "SUPERSEDED";
  currentStepNo: number;
  activeStepName: string | null;
  activeStepMode: string | null;
  approvalsSoFar: number;
  minApprovals: number;
  metrics: Record<string, unknown>;
  resolutionNote: string | null;
  resolvedAt: string | null;
}

export interface ApprovalDecision {
  id: string;
  decidedBy: string;
  decision: "APPROVE" | "REJECT";
  reason: string | null;
  decidedAt: string;
  via: "WEB" | "MOBILE";
}

export interface ApprovalStep {
  id: string;
  stepNo: number;
  name: string;
  mode: "SEQUENTIAL" | "PARALLEL_ALL" | "PARALLEL_ANY";
  approverPermission: string | null;
  approverScopeRule: "DOCUMENT_LOCATION" | "ORG" | "NAMED";
  minApprovals: number;
  status: "WAITING" | "ACTIVE" | "APPROVED" | "REJECTED" | "SKIPPED";
  activatedAt: string | null;
  completedAt: string | null;
  decisions: ApprovalDecision[];
}

export interface ApprovalHistoryItem {
  id: string;
  at: string;
  actorId: string | null;
  event: string;
  note: string | null;
  before: Record<string, unknown> | null;
  after: Record<string, unknown> | null;
}

export interface ApprovalRequestDetail {
  id: string;
  policyId: string;
  policyVersion: number;
  docType: string;
  docId: string;
  docNo: string;
  factoryId: string | null;
  warehouseId: string | null;
  requestedBy: string;
  requestedAt: string;
  status: "PENDING" | "APPROVED" | "REJECTED" | "CANCELLED" | "SUPERSEDED";
  currentStepNo: number;
  metrics: Record<string, unknown>;
  resolutionNote: string | null;
  resolvedAt: string | null;
  steps: ApprovalStep[];
  history: ApprovalHistoryItem[];
}

export interface ApprovalPolicyStep {
  id?: string;
  stepNo: number;
  name: string;
  mode: "SEQUENTIAL" | "PARALLEL_ALL" | "PARALLEL_ANY";
  approverPermission: string | null;
  approverScopeRule: "DOCUMENT_LOCATION" | "ORG" | "NAMED";
  minApprovals: number;
  condition: Record<string, unknown> | null;
  approvers?: { id?: string; staffProfileId?: string | null; roleId?: string | null }[];
}

export interface ApprovalPolicy {
  id: string;
  docType: string;
  name: string;
  version: number;
  status: "DRAFT" | "ACTIVE" | "RETIRED";
  scopeType: "ORG" | "LEGAL_ENTITY" | "FACTORY" | "WAREHOUSE";
  scopeId: string | null;
  allowSameApprover: boolean;
  validFrom: string | null;
  validTo: string | null;
  createdAt: string;
  updatedAt: string;
  steps: ApprovalPolicyStep[];
}

export interface ApprovalPolicyRequest {
  docType: string;
  name: string;
  version: number;
  scopeType: "ORG" | "LEGAL_ENTITY" | "FACTORY" | "WAREHOUSE";
  scopeId: string | null;
  allowSameApprover: boolean;
  steps: {
    stepNo: number;
    name: string;
    mode: "SEQUENTIAL" | "PARALLEL_ALL" | "PARALLEL_ANY";
    approverPermission: string | null;
    approverScopeRule: "DOCUMENT_LOCATION" | "ORG" | "NAMED";
    minApprovals: number;
    condition: Record<string, unknown> | null;
  }[];
}

export const approvalsApi = {
  inbox: (params: { docType?: string; factoryId?: string; limit?: number } = {}) =>
    apiClient.get<ApprovalRequestSummary[]>("/api/v1/approvals/inbox", { params }).then((r) => r.data),
  list: (params: { docType?: string; docId?: string; status?: string; limit?: number } = {}) =>
    apiClient.get<ApprovalRequestSummary[]>("/api/v1/approvals", { params }).then((r) => r.data),
  get: (id: string) =>
    apiClient.get<ApprovalRequestDetail>(`/api/v1/approvals/${id}`).then((r) => r.data),
  approve: (id: string, note?: string, key: string = crypto.randomUUID()) =>
    apiClient.post<ApprovalRequestDetail>(
      `/api/v1/approvals/${id}/approve`,
      { note: note || undefined, via: "WEB" },
      { headers: { "Idempotency-Key": key } },
    ).then((r) => r.data),
  reject: (id: string, reason: string, key: string = crypto.randomUUID()) =>
    apiClient.post<ApprovalRequestDetail>(
      `/api/v1/approvals/${id}/reject`,
      { reason, via: "WEB" },
      { headers: { "Idempotency-Key": key } },
    ).then((r) => r.data),
  cancel: (id: string, note?: string) =>
    apiClient.post<ApprovalRequestDetail>(`/api/v1/approvals/${id}/cancel`, { note: note || undefined }).then((r) => r.data),
};

export const approvalPoliciesApi = {
  list: (params: { docType?: string; status?: string } = {}) =>
    apiClient.get<ApprovalPolicy[]>("/api/v1/approval-policies", { params }).then((r) => r.data),
  get: (id: string) =>
    apiClient.get<ApprovalPolicy>(`/api/v1/approval-policies/${id}`).then((r) => r.data),
  create: (req: ApprovalPolicyRequest) =>
    apiClient.post<ApprovalPolicy>("/api/v1/approval-policies", req).then((r) => r.data),
  update: (id: string, req: ApprovalPolicyRequest) =>
    apiClient.put<ApprovalPolicy>(`/api/v1/approval-policies/${id}`, req).then((r) => r.data),
  activate: (id: string) =>
    apiClient.post<ApprovalPolicy>(`/api/v1/approval-policies/${id}/activate`).then((r) => r.data),
  retire: (id: string) =>
    apiClient.post<ApprovalPolicy>(`/api/v1/approval-policies/${id}/retire`).then((r) => r.data),
};
