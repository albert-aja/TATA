import type { WoStatus } from "./types";

export const woColor = (s: WoStatus) =>
  (s === "RELEASED" || s === "IN_PROGRESS" ? "info" : s === "COMPLETED" || s === "CLOSED" ? "success" : s === "ON_HOLD" ? "warning" : s === "CANCELLED" ? "error" : "default") as
    "info" | "success" | "warning" | "error" | "default";

export const woLabel = (s: string) => (s === "IN_PROGRESS" ? "In progress" : s === "ON_HOLD" ? "On hold" : s.charAt(0) + s.slice(1).toLowerCase());
