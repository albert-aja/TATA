import type { ScopeType } from "../../store/authStore";

export interface StaffMember { id: string; issuer: string; subject: string; fullName: string; email?: string | null; status: "ACTIVE" | "INACTIVE" }
export interface StaffInput { issuer: string; subject: string; fullName: string; email?: string }

export interface GrantRow {
  id: string;
  staffProfileId: string;
  roleCode: string;
  scopeType: ScopeType;
  scopeId: string | null;
  scopeName: string | null;
  validFrom: string | null;
  validTo: string | null;
  revokedAt: string | null;
}
export interface GrantInput { roleCode: string; scopeType: ScopeType; scopeId: string | null; validFrom?: string; validTo?: string }

export type GrantState = "Active" | "Revoked" | "Expired" | "Pending";

export function grantState(g: Pick<GrantRow, "revokedAt" | "validFrom" | "validTo">, now = Date.now()): GrantState {
  if (g.revokedAt) return "Revoked";
  if (g.validTo && new Date(g.validTo).getTime() <= now) return "Expired";
  if (g.validFrom && new Date(g.validFrom).getTime() > now) return "Pending";
  return "Active";
}
