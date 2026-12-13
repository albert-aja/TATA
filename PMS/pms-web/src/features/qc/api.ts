import { apiClient } from "../../lib/apiClient";
import type {
  DefectCode,
  DefectCodeCreateInput,
  DefectCodeUpdateInput,
  DefectCreateInput,
  InspectionCompleteInput,
  InspectionCreateInput,
  InspectionDetail,
  InspectionPlanCreateInput,
  InspectionPlanDetail,
  InspectionPlanSummary,
  InspectionResultUpsertItem,
  InspectionSummary,
  NcrCreateInput,
  NcrDetail,
  NcrSummary,
  QcAttachment,
  RecallCreateInput,
  RecallDetail,
  RecallFindingStatus,
  RecallSubjectType,
  RecallSummary,
  ReworkRequest,
} from "./types";

export const qcApi = {
  defectCodes: (active?: boolean) =>
    apiClient.get<DefectCode[]>("/api/v1/qc/defect-codes", { params: active === undefined ? {} : { active } }).then((r) => r.data),
  createDefectCode: (input: DefectCodeCreateInput) =>
    apiClient.post<DefectCode>("/api/v1/qc/defect-codes", input).then((r) => r.data),
  updateDefectCode: (id: string, input: DefectCodeUpdateInput) =>
    apiClient.put<DefectCode>(`/api/v1/qc/defect-codes/${id}`, input).then((r) => r.data),

  plans: (params: { appliesTo?: string; status?: string; itemId?: string; page?: number; size?: number } = {}) =>
    apiClient.get<InspectionPlanSummary[]>("/api/v1/qc/plans", { params }).then((r) => r.data),
  plan: (id: string) =>
    apiClient.get<InspectionPlanDetail>(`/api/v1/qc/plans/${id}`).then((r) => r.data),
  createPlan: (input: InspectionPlanCreateInput) =>
    apiClient.post<InspectionPlanDetail>("/api/v1/qc/plans", input).then((r) => r.data),
  activatePlan: (id: string) =>
    apiClient.post<InspectionPlanDetail>(`/api/v1/qc/plans/${id}/activate`).then((r) => r.data),
  archivePlan: (id: string) =>
    apiClient.post<InspectionPlanDetail>(`/api/v1/qc/plans/${id}/archive`).then((r) => r.data),
  newPlanVersion: (id: string) =>
    apiClient.post<InspectionPlanDetail>(`/api/v1/qc/plans/${id}/new-version`).then((r) => r.data),

  inspections: (params: { factoryId?: string; type?: string; status?: string; lotId?: string; page?: number; size?: number } = {}) =>
    apiClient.get<InspectionSummary[]>("/api/v1/qc/inspections", { params }).then((r) => r.data),
  inspection: (id: string) =>
    apiClient.get<InspectionDetail>(`/api/v1/qc/inspections/${id}`).then((r) => r.data),
  createInspection: (input: InspectionCreateInput, key: string) =>
    apiClient.post<InspectionDetail>("/api/v1/qc/inspections", input, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  upsertResults: (id: string, results: InspectionResultUpsertItem[]) =>
    apiClient.put<InspectionDetail>(`/api/v1/qc/inspections/${id}/results`, { results }).then((r) => r.data),
  addDefect: (id: string, input: DefectCreateInput, key: string) =>
    apiClient.post<InspectionDetail>(`/api/v1/qc/inspections/${id}/defects`, input, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  completeInspection: (id: string, input: InspectionCompleteInput, key: string) =>
    apiClient.post<InspectionDetail>(`/api/v1/qc/inspections/${id}/complete`, input, { headers: { "Idempotency-Key": key } }).then((r) => r.data),

  uploadAttachment: (inspectionId: string, file: File) => {
    const form = new FormData();
    form.append("file", file);
    return apiClient.post<QcAttachment>(`/api/v1/qc/inspections/${inspectionId}/attachments`, form).then((r) => r.data);
  },
  downloadAttachment: (attachmentId: string) =>
    apiClient.get<Blob>(`/api/v1/qc/attachments/${attachmentId}/download`, { responseType: "blob" }).then((r) => r.data),

  ncrs: (params: { factoryId?: string; status?: string; disposition?: string; page?: number; size?: number } = {}) =>
    apiClient.get<NcrSummary[]>("/api/v1/qc/ncrs", { params }).then((r) => r.data),
  ncr: (id: string) => apiClient.get<NcrDetail>(`/api/v1/qc/ncrs/${id}`).then((r) => r.data),
  createNcr: (input: NcrCreateInput, key: string) =>
    apiClient.post<NcrDetail>("/api/v1/qc/ncrs", input, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  submitNcr: (id: string) => apiClient.post<NcrDetail>(`/api/v1/qc/ncrs/${id}/submit`).then((r) => r.data),
  approveNcr: (id: string, note?: string) =>
    apiClient.post<NcrDetail>(`/api/v1/qc/ncrs/${id}/approve`, { note }).then((r) => r.data),
  rejectNcr: (id: string, reason: string) =>
    apiClient.post<NcrDetail>(`/api/v1/qc/ncrs/${id}/reject`, { reason }).then((r) => r.data),
  closeNcr: (id: string, closureNote?: string) =>
    apiClient.post<NcrDetail>(`/api/v1/qc/ncrs/${id}/close`, { closureNote }).then((r) => r.data),
  cancelNcr: (id: string, reason: string) =>
    apiClient.post<NcrDetail>(`/api/v1/qc/ncrs/${id}/cancel`, { reason }).then((r) => r.data),
  uploadNcrAttachment: (ncrId: string, file: File) => {
    const form = new FormData();
    form.append("file", file);
    return apiClient.post<QcAttachment>(`/api/v1/qc/ncrs/${ncrId}/attachments`, form).then((r) => r.data);
  },

  startRework: (id: string, woId?: string | null) =>
    apiClient.post<ReworkRequest>(`/api/v1/qc/reworks/${id}/start`, { woId: woId || undefined }).then((r) => r.data),
  completeRework: (id: string, completionNote?: string) =>
    apiClient.post<ReworkRequest>(`/api/v1/qc/reworks/${id}/complete`, { completionNote }).then((r) => r.data),
  cancelRework: (id: string, reason: string) =>
    apiClient.post<ReworkRequest>(`/api/v1/qc/reworks/${id}/cancel`, { reason }).then((r) => r.data),

  recalls: (params: { factoryId?: string; status?: string; page?: number; size?: number } = {}) =>
    apiClient.get<RecallSummary[]>("/api/v1/qc/recalls", { params }).then((r) => r.data),
  recall: (id: string) => apiClient.get<RecallDetail>(`/api/v1/qc/recalls/${id}`).then((r) => r.data),
  createRecall: (input: RecallCreateInput, key: string) =>
    apiClient.post<RecallDetail>("/api/v1/qc/recalls", input, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  addRecallSubject: (id: string, subjectType: RecallSubjectType, subjectId: string) =>
    apiClient.post<RecallDetail>(`/api/v1/qc/recalls/${id}/subjects`, { subjectType, subjectId }).then((r) => r.data),
  traceRecall: (id: string) => apiClient.post<RecallDetail>(`/api/v1/qc/recalls/${id}/trace`).then((r) => r.data),
  quarantineRecall: (id: string, reason?: string) =>
    apiClient.post<RecallDetail>(`/api/v1/qc/recalls/${id}/quarantine`, { reason }).then((r) => r.data),
  updateRecallFinding: (id: string, findingId: string, status: RecallFindingStatus, note?: string) =>
    apiClient.put<RecallDetail>(`/api/v1/qc/recalls/${id}/findings/${findingId}`, { status, note }).then((r) => r.data),
  closeRecall: (id: string, closureNote: string, force = false) =>
    apiClient.post<RecallDetail>(`/api/v1/qc/recalls/${id}/close`, { closureNote, force }).then((r) => r.data),
};
