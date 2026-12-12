import type { AdjustmentStatus } from "./types";

export const statusColor = (s: AdjustmentStatus) =>
  (s === "POSTED" ? "success" : s === "REJECTED" || s === "CANCELLED" ? "error" : s === "SUBMITTED" ? "warning" : "default") as "success" | "error" | "warning" | "default";
