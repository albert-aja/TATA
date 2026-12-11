import { render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { beforeEach, describe, expect, it } from "vitest";
import { useAuthStore } from "../store/authStore";
import ProtectedRoute from "./ProtectedRoute";

function renderAt(permission?: string, orgWide?: string) {
  render(
    <MemoryRouter initialEntries={["/secret"]}>
      <Routes>
        <Route path="/login" element={<div>login page</div>} />
        <Route path="/" element={<div>home page</div>} />
        <Route path="/secret" element={<ProtectedRoute requiredPermission={permission} requireOrgWide={orgWide}><div>secret content</div></ProtectedRoute>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe("ProtectedRoute", () => {
  beforeEach(() => useAuthStore.setState({ profile: null, loaded: true }));

  it("shows a spinner and no content until the profile has loaded", () => {
    useAuthStore.setState({ loaded: false });
    renderAt();
    expect(screen.getByRole("progressbar")).toBeInTheDocument();
    expect(screen.queryByText("secret content")).not.toBeInTheDocument();
  });

  it("redirects to /login without a profile", () => {
    renderAt();
    expect(screen.getByText("login page")).toBeInTheDocument();
  });

  it("redirects home when the required permission is missing", () => {
    useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions: ["ORG_VIEW"], grants: [] } });
    renderAt("STAFF_VIEW");
    expect(screen.getByText("home page")).toBeInTheDocument();
    expect(screen.queryByText("secret content")).not.toBeInTheDocument();
  });

  it("redirects home when a permission is held but not organization-wide", () => {
    useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions: ["STAFF_VIEW"], orgWidePermissions: [], grants: [] } });
    renderAt(undefined, "STAFF_VIEW");
    expect(screen.getByText("home page")).toBeInTheDocument();
  });

  it("renders children when the permission is organization-wide", () => {
    useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions: ["STAFF_VIEW"], orgWidePermissions: ["STAFF_VIEW"], grants: [] } });
    renderAt(undefined, "STAFF_VIEW");
    expect(screen.getByText("secret content")).toBeInTheDocument();
  });

  it("renders children when allowed", () => {
    useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions: ["STAFF_VIEW"], grants: [] } });
    renderAt("STAFF_VIEW");
    expect(screen.getByText("secret content")).toBeInTheDocument();
  });
});
