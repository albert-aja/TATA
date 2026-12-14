import { useQuery } from "@tanstack/react-query";
import { planningApi } from "./api";
import type { PlanListParams, PlanStatus, ScheduleParams } from "./types";

export function useProductionPlans(params: PlanListParams = {}) {
  return useQuery({
    queryKey: ["production-plans", params],
    queryFn: () => planningApi.plans(params),
  });
}

export function useProductionPlan(id?: string) {
  return useQuery({
    queryKey: ["production-plan", id],
    queryFn: () => planningApi.plan(id!),
    enabled: !!id,
  });
}

export function usePlanReadiness(id?: string) {
  return useQuery({
    queryKey: ["production-plan-readiness", id],
    queryFn: () => planningApi.readiness(id!),
    enabled: !!id,
  });
}

export function useScheduleView(params: ScheduleParams) {
  return useQuery({
    queryKey: ["planning-schedule", params],
    queryFn: () => planningApi.schedule(params),
    enabled: !!params.factoryId,
  });
}

export function planStatusColor(status: PlanStatus): "default" | "info" | "success" | "error" {
  switch (status) {
    case "DRAFT":
      return "default";
    case "CONFIRMED":
      return "info";
    case "CLOSED":
      return "success";
    case "CANCELLED":
      return "error";
  }
}
