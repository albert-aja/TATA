import { apiClient } from "../../lib/apiClient";
import type {
  CostReconciliationAlertDto,
  CostSnapshotDto,
  MarginRecordDto,
  MarginThresholdPolicyDto,
  OpeningCostEntryDto,
  ProfitabilityReportDto,
  PurchaseCostReferenceDto,
} from "./types";

export const costingMarginApi = {
  getProfitabilityReport: (params?: { viewMode?: string; storeId?: string; origin?: string }) =>
    apiClient.get<ProfitabilityReportDto>("/api/margins/reports/profitability", { params }).then((r) => r.data),

  listMarginRecords: (params?: { viewMode?: string; storeId?: string; origin?: string; costStatus?: string }) =>
    apiClient.get<MarginRecordDto[]>("/api/margins/records", { params }).then((r) => r.data),

  listSnapshots: (params?: { item?: string; lot?: string; factory?: string }) =>
    apiClient.get<CostSnapshotDto[]>("/api/costs/snapshots", { params }).then((r) => r.data),

  listAlerts: (status?: string) =>
    apiClient.get<CostReconciliationAlertDto[]>("/api/costs/alerts", { params: { status } }).then((r) => r.data),

  listOpeningEntries: () =>
    apiClient.get<OpeningCostEntryDto[]>("/api/costs/opening-entries").then((r) => r.data),

  decideOpeningEntry: (id: string, approve: boolean) =>
    apiClient.post<OpeningCostEntryDto>(`/api/costs/opening-entries/${id}/approve`, { approve }).then((r) => r.data),

  listPurchaseReferences: () =>
    apiClient.get<PurchaseCostReferenceDto[]>("/api/costs/purchase-references").then((r) => r.data),

  approvePurchaseReference: (id: string, approve: boolean) =>
    apiClient.post<PurchaseCostReferenceDto>(`/api/costs/purchase-references/${id}/approve`, { approve }).then((r) => r.data),

  listThresholdPolicies: () =>
    apiClient.get<MarginThresholdPolicyDto[]>("/api/margins/threshold-policies").then((r) => r.data),

  approveThresholdPolicy: (id: string, approve: boolean) =>
    apiClient.post<MarginThresholdPolicyDto>(`/api/margins/threshold-policies/${id}/approve`, { approve }).then((r) => r.data),
};
