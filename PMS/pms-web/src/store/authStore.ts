import { create } from "zustand";
import { queryClient } from "../lib/queryClient";

export type ScopeType = "ORG" | "LEGAL_ENTITY" | "FACTORY" | "WAREHOUSE";

export interface Grant {
  roleCode: string;
  scopeType: ScopeType;
  scopeId: string | null;
  scopeName: string | null;
}

export interface StaffProfile {
  id: string;
  fullName: string;
  email?: string | null;
  permissions: string[];
  /** Permissions held with organization-wide scope (the backend requires these for admin actions). Defaults to none. */
  orgWidePermissions?: string[];
  grants: Grant[];
}

interface AuthState {
  profile: StaffProfile | null;
  loaded: boolean;
  setProfile: (profile: StaffProfile | null) => void;
  setLoaded: (loaded: boolean) => void;
  hasPermission: (permission: string) => boolean;
  hasOrgWide: (permission: string) => boolean;
  clear: () => void;
}

/** UI-side copy of what /me returned. It only hides UI; the backend is the authority. */
export const useAuthStore = create<AuthState>((set, get) => ({
  profile: null,
  loaded: false,
  setProfile: (profile) => {
    // Never let one user's cached server data be shown to the next user in the same tab.
    if (get().profile?.id !== profile?.id) queryClient.clear();
    set({ profile });
  },
  setLoaded: (loaded) => set({ loaded }),
  hasPermission: (permission) => get().profile?.permissions.includes(permission) ?? false,
  hasOrgWide: (permission) => get().profile?.orgWidePermissions?.includes(permission) ?? false,
  clear: () => {
    queryClient.clear();
    set({ profile: null });
  },
}));
