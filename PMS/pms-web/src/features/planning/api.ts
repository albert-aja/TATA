import { apiClient } from "../../lib/apiClient";
import type {
  GenerateWorkOrdersRequest,
  GenerateWorkOrdersResult,
  PlanListParams,
  PlanReadiness,
  ProductionPlan,
  ProductionPlanRequest,
  ProductionPlanSummary,
  RescheduleWorkOrderRequest,
  ScheduleParams,
  ScheduleView,
} from "./types";

export const planningApi = {
  plans: (params: PlanListParams = {}) =>
    apiClient.get<ProductionPlanSummary[]>("/api/v1/production-plans", { params }).then((r) => r.data),
  plan: (id: string) =>
    apiClient.get<ProductionPlan>(`/api/v1/production-plans/${id}`).then((r) => r.data),
  readiness: (id: string) =>
    apiClient.get<PlanReadiness>(`/api/v1/production-plans/${id}/readiness`).then((r) => r.data),
  createPlan: (input: ProductionPlanRequest) =>
    apiClient.post<ProductionPlan>("/api/v1/production-plans", input).then((r) => r.data),
  updatePlan: (id: string, input: ProductionPlanRequest) =>
    apiClient.put<ProductionPlan>(`/api/v1/production-plans/${id}`, input).then((r) => r.data),
  confirmPlan: (id: string) =>
    apiClient.post<ProductionPlan>(`/api/v1/production-plans/${id}/confirm`).then((r) => r.data),
  generateWorkOrders: (id: string, input: GenerateWorkOrdersRequest = {}) =>
    apiClient.post<GenerateWorkOrdersResult>(`/api/v1/production-plans/${id}/generate-work-orders`, input).then((r) => r.data),
  closePlan: (id: string) =>
    apiClient.post<ProductionPlan>(`/api/v1/production-plans/${id}/close`).then((r) => r.data),
  cancelPlan: (id: string, reason: string) =>
    apiClient.post<ProductionPlan>(`/api/v1/production-plans/${id}/cancel`, { reason }).then((r) => r.data),
  schedule: (params: ScheduleParams) =>
    apiClient.get<ScheduleView>("/api/v1/planning/schedule", { params }).then((r) => r.data),
  rescheduleWorkOrder: (id: string, input: RescheduleWorkOrderRequest) =>
    apiClient.post(`/api/v1/planning/work-orders/${id}/reschedule`, input).then((r) => r.data),
};
