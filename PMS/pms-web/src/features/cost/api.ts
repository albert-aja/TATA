import { apiClient } from "../../lib/apiClient";
import type {
  CostAdjustment,
  CostRate,
  CostRateCreateInput,
  CostRateUpdateInput,
  LifecycleHistoryEntry,
  OverheadPool,
  OverheadRule,
  OverheadRuleInput,
  ProductionCostDetail,
  ProductionCostSummary,
  StandardCostCreateInput,
  StandardCostDetail,
  StandardCostRollupInput,
  StandardCostSummary,
  StandardCostUpdateInput,
  VarianceReport,
} from "./types";

export const costApi = {
  rates: (params: { factoryId?: string; rateType?: string; status?: string } = {}) =>
    apiClient.get<CostRate[]>("/api/v1/cost/rates", { params }).then((r) => r.data),
  effectiveRate: (params: { factoryId: string; rateType: string; workstationId?: string; asOf?: string }) =>
    apiClient.get<CostRate>("/api/v1/cost/rates/effective", { params }).then((r) => r.data),
  rateHistory: (id: string) =>
    apiClient.get<LifecycleHistoryEntry[]>(`/api/v1/cost/rates/${id}/history`).then((r) => r.data),
  createRate: (input: CostRateCreateInput) =>
    apiClient.post<CostRate>("/api/v1/cost/rates", input).then((r) => r.data),
  updateRate: (id: string, input: CostRateUpdateInput) =>
    apiClient.put<CostRate>(`/api/v1/cost/rates/${id}`, input).then((r) => r.data),
  submitRate: (id: string) =>
    apiClient.post<CostRate>(`/api/v1/cost/rates/${id}/submit`).then((r) => r.data),
  approveRate: (id: string) =>
    apiClient.post<CostRate>(`/api/v1/cost/rates/${id}/approve`).then((r) => r.data),
  rejectRate: (id: string, reason: string) =>
    apiClient.post<CostRate>(`/api/v1/cost/rates/${id}/reject`, { reason }).then((r) => r.data),

  overheadPools: (params: { factoryId?: string } = {}) =>
    apiClient.get<OverheadPool[]>("/api/v1/cost/overhead-pools", { params }).then((r) => r.data),
  createOverheadPool: (input: { factoryId: string; code: string; name: string }) =>
    apiClient.post<OverheadPool>("/api/v1/cost/overhead-pools", input).then((r) => r.data),
  setOverheadPoolActive: (id: string, active: boolean) =>
    apiClient.patch<OverheadPool>(`/api/v1/cost/overhead-pools/${id}/active`, { active }).then((r) => r.data),
  overheadRules: (params: { factoryId?: string; poolId?: string; status?: string } = {}) =>
    apiClient.get<OverheadRule[]>("/api/v1/cost/overhead-rules", { params }).then((r) => r.data),
  overheadRuleHistory: (id: string) =>
    apiClient.get<LifecycleHistoryEntry[]>(`/api/v1/cost/overhead-rules/${id}/history`).then((r) => r.data),
  createOverheadRule: (poolId: string, input: OverheadRuleInput) =>
    apiClient.post<OverheadRule>(`/api/v1/cost/overhead-pools/${poolId}/rules`, input).then((r) => r.data),
  updateOverheadRule: (id: string, input: OverheadRuleInput) =>
    apiClient.put<OverheadRule>(`/api/v1/cost/overhead-rules/${id}`, input).then((r) => r.data),
  submitOverheadRule: (id: string) =>
    apiClient.post<OverheadRule>(`/api/v1/cost/overhead-rules/${id}/submit`).then((r) => r.data),
  approveOverheadRule: (id: string) =>
    apiClient.post<OverheadRule>(`/api/v1/cost/overhead-rules/${id}/approve`).then((r) => r.data),
  rejectOverheadRule: (id: string, reason: string) =>
    apiClient.post<OverheadRule>(`/api/v1/cost/overhead-rules/${id}/reject`, { reason }).then((r) => r.data),

  standards: (params: { factoryId?: string; itemId?: string; status?: string } = {}) =>
    apiClient.get<StandardCostSummary[]>("/api/v1/cost/standards", { params }).then((r) => r.data),
  effectiveStandard: (params: { factoryId: string; itemId: string; asOf?: string }) =>
    apiClient.get<StandardCostDetail>("/api/v1/cost/standards/effective", { params }).then((r) => r.data),
  standard: (revisionId: string) =>
    apiClient.get<StandardCostDetail>(`/api/v1/cost/standards/${revisionId}`).then((r) => r.data),
  createStandard: (input: StandardCostCreateInput) =>
    apiClient.post<StandardCostDetail>("/api/v1/cost/standards", input).then((r) => r.data),
  rollupStandard: (input: StandardCostRollupInput) =>
    apiClient.post<StandardCostDetail>("/api/v1/cost/standards/rollup", input).then((r) => r.data),
  updateStandard: (revisionId: string, input: StandardCostUpdateInput) =>
    apiClient.put<StandardCostDetail>(`/api/v1/cost/standards/${revisionId}`, input).then((r) => r.data),
  submitStandard: (revisionId: string) =>
    apiClient.post<StandardCostDetail>(`/api/v1/cost/standards/${revisionId}/submit`).then((r) => r.data),
  approveStandard: (revisionId: string) =>
    apiClient.post<StandardCostDetail>(`/api/v1/cost/standards/${revisionId}/approve`).then((r) => r.data),
  rejectStandard: (revisionId: string, reason: string) =>
    apiClient.post<StandardCostDetail>(`/api/v1/cost/standards/${revisionId}/reject`, { reason }).then((r) => r.data),

  productionCosts: (params: { factoryId?: string; woId?: string; status?: string } = {}) =>
    apiClient.get<ProductionCostSummary[]>("/api/v1/cost/production", { params }).then((r) => r.data),
  productionCost: (id: string) =>
    apiClient.get<ProductionCostDetail>(`/api/v1/cost/production/${id}`).then((r) => r.data),
  computeProductionCost: (input: { woId: string; materialUnitPrices?: Record<string, number> }) =>
    apiClient.post<ProductionCostDetail>("/api/v1/cost/production/compute", input).then((r) => r.data),
  waiveCompleteness: (id: string, input: { component: string; reason: string }) =>
    apiClient.post<ProductionCostDetail>(`/api/v1/cost/production/${id}/waive`, input).then((r) => r.data),
  finalizeProductionCost: (id: string) =>
    apiClient.post<ProductionCostDetail>(`/api/v1/cost/production/${id}/finalize`).then((r) => r.data),
  adjustments: (params: { factoryId?: string; productionCostId?: string } = {}) =>
    apiClient.get<CostAdjustment[]>("/api/v1/cost/adjustments", { params }).then((r) => r.data),
  createAdjustment: (productionCostId: string, input: { reasonCode: string; reasonText: string; elementDeltas: Record<string, number> }) =>
    apiClient.post<CostAdjustment>(`/api/v1/cost/production/${productionCostId}/adjustments`, input).then((r) => r.data),
  submitAdjustment: (adjId: string) =>
    apiClient.post<CostAdjustment>(`/api/v1/cost/adjustments/${adjId}/submit`).then((r) => r.data),
  approveAdjustment: (adjId: string) =>
    apiClient.post<CostAdjustment>(`/api/v1/cost/adjustments/${adjId}/approve`).then((r) => r.data),
  rejectAdjustment: (adjId: string, reason: string) =>
    apiClient.post<CostAdjustment>(`/api/v1/cost/adjustments/${adjId}/reject`, { reason }).then((r) => r.data),
  variances: (params: { factoryId?: string; woId?: string } = {}) =>
    apiClient.get<VarianceReport>("/api/v1/cost/variances", { params }).then((r) => r.data),
};
