import { useQuery } from "@tanstack/react-query";
import { opsApi } from "./api";

export function useOpsHealthSummary() {
  return useQuery({
    queryKey: ["ops-health-summary"],
    queryFn: () => opsApi.healthSummary(),
  });
}
