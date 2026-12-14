import { apiClient } from "../../lib/apiClient";
import type { OpsHealthSummary } from "./types";

export const opsApi = {
  healthSummary: () =>
    apiClient.get<OpsHealthSummary>("/api/v1/ops/health-summary").then((r) => r.data),
};
