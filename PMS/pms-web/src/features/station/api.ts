import { apiClient } from "../../lib/apiClient";
import type { StationView } from "./types";

export const stationApi = {
  get: (workstationId: string) =>
    apiClient.get<StationView>(`/api/v1/workstations/${workstationId}/station`).then((r) => r.data),
};
