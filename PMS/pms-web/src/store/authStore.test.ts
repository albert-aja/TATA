import { beforeEach, describe, expect, it } from "vitest";
import { queryClient } from "../lib/queryClient";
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

  it("hasOrgWide is true only for organization-wide permissions", () => {
    useAuthStore.getState().setProfile({ ...profile, permissions: ["STAFF_VIEW", "ORG_VIEW"], orgWidePermissions: ["STAFF_VIEW"] });
    expect(useAuthStore.getState().hasOrgWide("STAFF_VIEW")).toBe(true);
    expect(useAuthStore.getState().hasOrgWide("ORG_VIEW")).toBe(false);
  });

  it("clears cached query data on clear() so the next user never sees it", () => {
    queryClient.setQueryData(["staff"], [{ id: "secret" }]);
    useAuthStore.getState().setProfile(profile);
    useAuthStore.getState().clear();
    expect(queryClient.getQueryData(["staff"])).toBeUndefined();
  });

  it("clears cached query data when a different user's profile replaces the previous one", () => {
    useAuthStore.getState().setProfile(profile);
    queryClient.setQueryData(["staff"], [{ id: "secret" }]);
    useAuthStore.getState().setProfile({ ...profile, id: "2" });
    expect(queryClient.getQueryData(["staff"])).toBeUndefined();
  });

  it("keeps cached data when the same user's profile is refreshed", () => {
    useAuthStore.getState().setProfile(profile);
    queryClient.setQueryData(["staff"], [{ id: "x" }]);
    useAuthStore.getState().setProfile({ ...profile, permissions: ["ORG_VIEW", "STAFF_VIEW"] });
    expect(queryClient.getQueryData(["staff"])).toEqual([{ id: "x" }]);
  });
});
