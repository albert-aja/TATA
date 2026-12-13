import type { PoStatus, ReceiptStatus, SupplierReturnStatus } from "./types";

type Color = "success" | "error" | "warning" | "info" | "default";
export const poStatusColor = (s: PoStatus): Color =>
  s === "APPROVED" || s === "CLOSED" ? "success" : s === "REJECTED" || s === "CANCELLED" ? "error" : s === "SUBMITTED" || s === "PARTIAL" ? "warning" : "default";
export const receiptStatusColor = (s: ReceiptStatus): Color => (s === "POSTED" ? "success" : s === "CANCELLED" ? "error" : "default");
export const supplierReturnColor = (s: SupplierReturnStatus): Color =>
  s === "APPROVED" || s === "DISPATCHED" || s === "CLOSED" ? "success" : s === "CANCELLED" || s === "REJECTED" ? "error" : s === "SUBMITTED" ? "warning" : "default";
export const titleCase = (s: string) => s.charAt(0) + s.slice(1).toLowerCase();
export const qtyText = (n: number) => Number(n).toLocaleString("en-US", { maximumFractionDigits: 4 });
export const apiMessage = (e: unknown, fallback: string) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? fallback;
export const httpStatus = (e: unknown) => (e as { response?: { status?: number } } | null)?.response?.status;
