import type { InternalAxiosRequestConfig } from "axios";
import { beforeEach, describe, expect, it, vi } from "vitest";

const signOut = vi.fn().mockResolvedValue({});
const getSession = vi.fn();
vi.mock("./supabaseClient", () => ({ supabase: { auth: { getSession: () => getSession(), signOut: () => signOut() } } }));
const enqueue = vi.fn();
vi.mock("notistack", () => ({ enqueueSnackbar: (...a: unknown[]) => enqueue(...a) }));

import { useAuthStore } from "../store/authStore";
import { apiClient } from "./apiClient";

function adapterReturning(status: number, data: unknown = {}) {
  return async (config: InternalAxiosRequestConfig) => {
    if (status >= 400) {
      throw Object.assign(new Error(`status ${status}`), { isAxiosError: true, config, response: { status, data, headers: {}, config } });
    }
    return { data, status, statusText: "OK", headers: {}, config };
  };
}

describe("apiClient", () => {
  beforeEach(() => {
    signOut.mockClear();
    enqueue.mockClear();
    useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions: [], grants: [] }, loaded: true });
  });

  it("adds the bearer token from the Supabase session", async () => {
    getSession.mockResolvedValue({ data: { session: { access_token: "tok-123" } } });
    let seen: string | undefined;
    apiClient.defaults.adapter = async (config) => {
      seen = String(config.headers.Authorization);
      return { data: {}, status: 200, statusText: "OK", headers: {}, config };
    };
    await apiClient.get("/x");
    expect(seen).toBe("Bearer tok-123");
  });

  it("on 401 signs out, clears the profile and shows no error toast", async () => {
    getSession.mockResolvedValue({ data: { session: null } });
    apiClient.defaults.adapter = adapterReturning(401);
    await expect(apiClient.get("/x")).rejects.toBeDefined();
    expect(signOut).toHaveBeenCalledTimes(1);
    expect(useAuthStore.getState().profile).toBeNull();
    expect(enqueue).not.toHaveBeenCalled();
  });

  it("on other errors shows the backend message and keeps the session", async () => {
    getSession.mockResolvedValue({ data: { session: null } });
    apiClient.defaults.adapter = adapterReturning(422, { message: "bad state" });
    await expect(apiClient.get("/x")).rejects.toBeDefined();
    expect(enqueue).toHaveBeenCalledWith("bad state", { variant: "error" });
    expect(signOut).not.toHaveBeenCalled();
    expect(useAuthStore.getState().profile).not.toBeNull();
  });
});
