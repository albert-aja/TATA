import { useQuery } from "@tanstack/react-query";
import { integrationApi } from "./api";

export function useIntegrationPartners() {
  return useQuery({
    queryKey: ["integration-partners"],
    queryFn: () => integrationApi.partners(),
  });
}

export function useOutboxEvents(status?: string) {
  return useQuery({
    queryKey: ["integration-outbox", status],
    queryFn: () => integrationApi.outbox({ status: status || undefined }),
  });
}

export function useShipmentReconciliations(status?: string) {
  return useQuery({
    queryKey: ["integration-reconciliations", status],
    queryFn: () => integrationApi.reconciliations({ status: status || undefined }),
  });
}
