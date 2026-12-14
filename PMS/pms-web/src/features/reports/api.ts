import { apiClient } from "../../lib/apiClient";
import type {
  CostVarianceReport,
  DispatchReport,
  InventoryReport,
  OeeReport,
  ProductionReport,
  QcReport,
  ReportFilterParams,
} from "./types";

export const reportsApi = {
  inventory: (params: { factoryId?: string; inventoryClass?: string } = {}) =>
    apiClient.get<InventoryReport>("/api/v1/reports/inventory", { params }).then((r) => r.data),
  dispatch: (params: ReportFilterParams = {}) =>
    apiClient.get<DispatchReport>("/api/v1/reports/dispatch", { params }).then((r) => r.data),
  production: (params: ReportFilterParams = {}) =>
    apiClient.get<ProductionReport>("/api/v1/reports/production", { params }).then((r) => r.data),
  oee: (params: ReportFilterParams = {}) =>
    apiClient.get<OeeReport>("/api/v1/reports/oee", { params }).then((r) => r.data),
  quality: (params: ReportFilterParams = {}) =>
    apiClient.get<QcReport>("/api/v1/reports/quality", { params }).then((r) => r.data),
  costVariances: (params: { factoryId?: string } = {}) =>
    apiClient.get<CostVarianceReport>("/api/v1/cost/variances", { params }).then((r) => r.data),
  downloadCsv: async (endpoint: string, params: Record<string, string | undefined>, filename: string) => {
    const res = await apiClient.get<Blob>(endpoint, { params, responseType: "blob" });
    const url = URL.createObjectURL(res.data);
    const a = document.createElement("a");
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  },
};
