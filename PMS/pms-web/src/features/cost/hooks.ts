import { useQuery } from "@tanstack/react-query";
import { costApi } from "./api";
import type { CostLifecycleStatus } from "./types";

export function costStatusColor(status: CostLifecycleStatus): "default" | "warning" | "info" | "success" | "secondary" {
  switch (status) {
    case "DRAFT":
      return "default";
    case "SUBMITTED":
      return "warning";
    case "APPROVED":
      return "info";
    case "EFFECTIVE":
      return "success";
    case "SUPERSEDED":
      return "secondary";
  }
}

export function useCostRates(params: { factoryId?: string; rateType?: string; status?: string }) {
  return useQuery({ queryKey: ["cost-rates", params], queryFn: () => costApi.rates(params) });
}

export function useOverheadPools(factoryId?: string) {
  return useQuery({
    queryKey: ["overhead-pools", factoryId ?? ""],
    queryFn: () => costApi.overheadPools({ factoryId: factoryId || undefined }),
  });
}

export function useOverheadRules(params: { factoryId?: string; poolId?: string; status?: string }) {
  return useQuery({ queryKey: ["overhead-rules", params], queryFn: () => costApi.overheadRules(params) });
}

export function useStandards(params: { factoryId?: string; itemId?: string; status?: string }) {
  return useQuery({ queryKey: ["cost-standards", params], queryFn: () => costApi.standards(params) });
}

export function useStandardDetail(revisionId: string) {
  return useQuery({
    queryKey: ["cost-standard", revisionId],
    queryFn: () => costApi.standard(revisionId),
    enabled: !!revisionId,
  });
}

export function useProductionCosts(params: { factoryId?: string; woId?: string; status?: string }) {
  return useQuery({ queryKey: ["production-costs", params], queryFn: () => costApi.productionCosts(params) });
}

export function useProductionCostDetail(id: string) {
  return useQuery({
    queryKey: ["production-cost", id],
    queryFn: () => costApi.productionCost(id),
    enabled: !!id,
  });
}

export function useVariances(params: { factoryId?: string; woId?: string }) {
  return useQuery({ queryKey: ["cost-variances", params], queryFn: () => costApi.variances(params) });
}
