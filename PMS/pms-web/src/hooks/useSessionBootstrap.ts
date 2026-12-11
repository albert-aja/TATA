import { useEffect } from "react";
import { apiClient } from "../lib/apiClient";
import { supabase } from "../lib/supabaseClient";
import { useAuthStore, type Grant } from "../store/authStore";

interface MeResponse {
  staffProfileId: string;
  fullName: string;
  email?: string | null;
  permissions: string[];
  orgWidePermissions?: string[];
  grants: Grant[];
}

/** Loads /api/v1/me whenever the Supabase session changes. No session or a failing /me means "not signed in to PMS". */
export function useSessionBootstrap() {
  const setProfile = useAuthStore((s) => s.setProfile);
  const setLoaded = useAuthStore((s) => s.setLoaded);

  useEffect(() => {
    let cancelled = false;
    const load = async (hasSession: boolean) => {
      if (!hasSession) {
        setProfile(null);
        setLoaded(true);
        return;
      }
      // A fresh sign-in must wait for /me; otherwise ProtectedRoute sees loaded + no profile and bounces to /login.
      // A token refresh with a profile already loaded must not flash the spinner.
      if (!useAuthStore.getState().profile) setLoaded(false);
      try {
        const { data } = await apiClient.get<MeResponse>("/api/v1/me");
        if (!cancelled) {
          setProfile({ id: data.staffProfileId, fullName: data.fullName, email: data.email, permissions: data.permissions, orgWidePermissions: data.orgWidePermissions ?? [], grants: data.grants });
        }
      } catch {
        if (!cancelled) setProfile(null);
      } finally {
        if (!cancelled) setLoaded(true);
      }
    };

    supabase.auth.getSession().then(({ data }) => load(!!data.session));
    const { data: sub } = supabase.auth.onAuthStateChange((_event, session) => {
      void load(!!session);
    });
    return () => {
      cancelled = true;
      sub.subscription.unsubscribe();
    };
  }, [setProfile, setLoaded]);
}
