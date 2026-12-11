import { act, renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

type AuthCallback = (event: string, session: unknown) => void;
let authCallback: AuthCallback = () => {};
const getSession = vi.fn();
vi.mock("../lib/supabaseClient", () => ({
  supabase: {
    auth: {
      getSession: () => getSession(),
      onAuthStateChange: (cb: AuthCallback) => { authCallback = cb; return { data: { subscription: { unsubscribe: vi.fn() } } }; },
    },
  },
}));
const get = vi.fn();
vi.mock("../lib/apiClient", () => ({ apiClient: { get: (u: string) => get(u) } }));

import { useAuthStore } from "../store/authStore";
import { useSessionBootstrap } from "./useSessionBootstrap";

const me = { staffProfileId: "p1", fullName: "Jane", email: "j@x.test", permissions: ["ORG_VIEW"], orgWidePermissions: ["ORG_VIEW"], grants: [] };

describe("useSessionBootstrap", () => {
  beforeEach(() => {
    useAuthStore.setState({ profile: null, loaded: false });
    getSession.mockReset().mockResolvedValue({ data: { session: null } });
    get.mockReset();
  });

  it("marks the app loaded and signed-out when there is no session", async () => {
    renderHook(() => useSessionBootstrap());
    await waitFor(() => expect(useAuthStore.getState().loaded).toBe(true));
    expect(useAuthStore.getState().profile).toBeNull();
  });

  it("goes back to loading while /me is fetched after a fresh sign-in, so ProtectedRoute does not bounce to /login", async () => {
    let resolveMe: (v: unknown) => void = () => {};
    get.mockReturnValue(new Promise((r) => { resolveMe = r; }));
    renderHook(() => useSessionBootstrap());
    await waitFor(() => expect(useAuthStore.getState().loaded).toBe(true));

    act(() => authCallback("SIGNED_IN", { access_token: "t" }));
    expect(useAuthStore.getState().loaded).toBe(false);
    expect(useAuthStore.getState().profile).toBeNull();

    await act(async () => { resolveMe({ data: me }); });
    await waitFor(() => expect(useAuthStore.getState().loaded).toBe(true));
    expect(useAuthStore.getState().profile?.id).toBe("p1");
    expect(useAuthStore.getState().profile?.orgWidePermissions).toEqual(["ORG_VIEW"]);
  });

  it("ends signed-out and loaded when /me fails", async () => {
    get.mockRejectedValue({ response: { status: 401 } });
    renderHook(() => useSessionBootstrap());
    await waitFor(() => expect(useAuthStore.getState().loaded).toBe(true));
    act(() => authCallback("SIGNED_IN", { access_token: "t" }));
    await waitFor(() => expect(useAuthStore.getState().loaded).toBe(true));
    expect(useAuthStore.getState().profile).toBeNull();
  });

  it("does not flash the loading state on a token refresh when a profile is already loaded", async () => {
    get.mockResolvedValue({ data: me });
    renderHook(() => useSessionBootstrap());
    await waitFor(() => expect(useAuthStore.getState().loaded).toBe(true));
    act(() => authCallback("SIGNED_IN", { access_token: "t" }));
    await waitFor(() => expect(useAuthStore.getState().profile).not.toBeNull());
    act(() => authCallback("TOKEN_REFRESHED", { access_token: "t2" }));
    expect(useAuthStore.getState().loaded).toBe(true);
  });
});
