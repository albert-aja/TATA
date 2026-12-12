import type { PalletStatus, PutawayStatus } from "./types";

export const titleCase = (s: string) => s.charAt(0) + s.slice(1).toLowerCase();
export const qtyText = (n: number) => Number(n).toLocaleString("en-US", { maximumFractionDigits: 4 });
export const apiMessage = (e: unknown, fallback: string) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? fallback;
export const httpStatus = (e: unknown) => (e as { response?: { status?: number } } | null)?.response?.status;
export const palletColor = (s: PalletStatus) => (s === "OPEN" ? "success" : "default") as "success" | "default";
export const putawayColor = (s: PutawayStatus) => (s === "DONE" ? "success" : s === "CANCELLED" ? "error" : "warning") as "success" | "error" | "warning";
