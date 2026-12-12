import type { BomVersionStatus } from "./types";

export const versionColor = (s: BomVersionStatus) =>
  (s === "APPROVED" ? "success" : s === "RETIRED" ? "error" : s === "IN_REVIEW" ? "warning" : "default") as "success" | "error" | "warning" | "default";

export const versionLabel = (s: BomVersionStatus) => (s === "IN_REVIEW" ? "In review" : s.charAt(0) + s.slice(1).toLowerCase());
