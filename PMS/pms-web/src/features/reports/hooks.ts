import { useQuery } from "@tanstack/react-query";
import { reportsApi } from "./api";

export function useInventoryReport(factoryId?: string, inventoryClass?: string, enabled = true) {
  return useQuery({
    queryKey: ["report-inventory", factoryId, inventoryClass],
    queryFn: () => reportsApi.inventory({ factoryId, inventoryClass }),
    enabled,
  });
}

export function useDispatchReport(factoryId?: string, from?: string, to?: string, enabled = true) {
  return useQuery({
    queryKey: ["report-dispatch", factoryId, from, to],
    queryFn: () => reportsApi.dispatch({ factoryId, from, to }),
    enabled,
  });
}

export function useProductionReport(factoryId?: string, from?: string, to?: string, enabled = true) {
  return useQuery({
    queryKey: ["report-production", factoryId, from, to],
    queryFn: () => reportsApi.production({ factoryId, from, to }),
    enabled,
  });
}

export function useOeeReport(factoryId?: string, from?: string, to?: string, enabled = true) {
  return useQuery({
    queryKey: ["report-oee", factoryId, from, to],
    queryFn: () => reportsApi.oee({ factoryId, from, to }),
    enabled,
  });
}

export function useQualityReport(factoryId?: string, from?: string, to?: string, enabled = true) {
  return useQuery({
    queryKey: ["report-quality", factoryId, from, to],
    queryFn: () => reportsApi.quality({ factoryId, from, to }),
    enabled,
  });
}

export function useCostVarianceReport(factoryId?: string, enabled = true) {
  return useQuery({
    queryKey: ["report-cost-variance", factoryId],
    queryFn: () => reportsApi.costVariances({ factoryId }),
    enabled,
  });
}
