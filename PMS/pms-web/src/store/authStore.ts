import { create } from "zustand";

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
  grants: Grant[];
}

interface AuthState {
  profile: StaffProfile | null;
  loaded: boolean;
  setProfile: (profile: StaffProfile | null) => void;
  setLoaded: (loaded: boolean) => void;
  hasPermission: (permission: string) => boolean;
  clear: () => void;
}

/** UI-side copy of what /me returned. It only hides UI; the backend is the authority. */
export const useAuthStore = create<AuthState>((set, get) => ({
  profile: null,
  loaded: false,
  setProfile: (profile) => set({ profile }),
  setLoaded: (loaded) => set({ loaded }),
  hasPermission: (permission) => get().profile?.permissions.includes(permission) ?? false,
  clear: () => set({ profile: null }),
}));
