import { beforeEach, describe, expect, it } from "vitest";
import { useAuthStore } from "./authStore";

const profile = { id: "1", fullName: "A", permissions: ["ORG_VIEW"], grants: [] };

describe("authStore", () => {
  beforeEach(() => useAuthStore.setState({ profile: null, loaded: false }));

  it("hasPermission is true only for granted permissions", () => {
    useAuthStore.getState().setProfile(profile);
    expect(useAuthStore.getState().hasPermission("ORG_VIEW")).toBe(true);
    expect(useAuthStore.getState().hasPermission("STAFF_VIEW")).toBe(false);
  });

  it("is false for everything without a profile and after clear()", () => {
    expect(useAuthStore.getState().hasPermission("ORG_VIEW")).toBe(false);
    useAuthStore.getState().setProfile(profile);
    useAuthStore.getState().clear();
    expect(useAuthStore.getState().profile).toBeNull();
    expect(useAuthStore.getState().hasPermission("ORG_VIEW")).toBe(false);
  });
});
