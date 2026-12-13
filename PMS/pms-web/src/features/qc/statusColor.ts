import type { QcInspectionStatus, QcPlanStatus, QcSeverity } from "./types";

type ChipColor = "success" | "error" | "warning" | "info" | "default";

export const inspectionStatusColor = (s: QcInspectionStatus | string): ChipColor =>
  s === "PASSED" ? "success" : s === "FAILED" ? "error" : s === "CONDITIONAL" ? "warning" : "info";

export const planStatusColor = (s: QcPlanStatus): ChipColor =>
  s === "ACTIVE" ? "success" : s === "ARCHIVED" ? "default" : "warning";

export const severityColor = (s: QcSeverity): ChipColor =>
  s === "CRITICAL" ? "error" : s === "MAJOR" ? "warning" : "default";

export const qcReceiptColor = (s?: string): ChipColor =>
  s === "PASSED" ? "success" : s === "FAILED" ? "error" : s === "CONDITIONAL" || s === "PENDING" ? "warning" : "default";

export const ncrStatusColor = (s: string): ChipColor =>
  s === "APPROVED" || s === "CLOSED" ? "success" : s === "CANCELLED" ? "error" : s === "SUBMITTED" ? "warning" : "info";

export const recallStatusColor = (s: string): ChipColor =>
  s === "CLOSED" ? "success" : s === "ACTION_IN_PROGRESS" ? "warning" : "error";
