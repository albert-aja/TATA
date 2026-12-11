import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const list = vi.fn();
const deactivate = vi.fn();
const activate = vi.fn();
vi.mock("./api", () => ({
  staffApi: { list: () => list(), deactivate: (id: string) => deactivate(id), activate: (id: string) => activate(id), create: vi.fn(), grants: vi.fn().mockResolvedValue([]), createGrant: vi.fn(), revokeGrant: vi.fn() },
}));
vi.mock("../roles/api", () => ({ rolesApi: { list: vi.fn().mockResolvedValue([]) } }));
vi.mock("../org/api", () => ({ orgApi: { legalEntities: vi.fn().mockResolvedValue([]), factories: vi.fn().mockResolvedValue([]), warehouses: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import StaffListPage from "./StaffListPage";

const people = [
  { id: "me", issuer: "i", subject: "s1", fullName: "Admin Me", email: "me@x.test", status: "ACTIVE" },
  { id: "p2", issuer: "i", subject: "s2", fullName: "Pat Other", email: null, status: "ACTIVE" },
  { id: "p3", issuer: "i", subject: "s3", fullName: "Gone Person", email: null, status: "INACTIVE" },
];

function as(permissions: string[], orgWide: string[] = permissions) {
  useAuthStore.setState({ profile: { id: "me", fullName: "Admin Me", permissions, orgWidePermissions: orgWide, grants: [] }, loaded: true });
}
const rowOf = (name: string) => screen.getByText(name).closest("tr") as HTMLElement;

describe("StaffListPage", () => {
  beforeEach(() => {
    list.mockReset().mockResolvedValue(people);
    deactivate.mockReset().mockResolvedValue({});
    activate.mockReset().mockResolvedValue({});
  });

  it("shows staff with an INACTIVE status chip", async () => {
    as(["STAFF_VIEW"]);
    renderWithProviders(<StaffListPage />);
    await screen.findByText("Pat Other");
    expect(within(rowOf("Gone Person")).getByText(/inactive/i)).toBeInTheDocument();
    expect(within(rowOf("Pat Other")).getByText(/^active$/i)).toBeInTheDocument();
  });

  it("hides management actions without STAFF_MANAGE", async () => {
    as(["STAFF_VIEW"]);
    renderWithProviders(<StaffListPage />);
    await screen.findByText("Pat Other");
    expect(screen.queryByRole("button", { name: /new staff/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /deactivate/i })).not.toBeInTheDocument();
  });

  it("hides management actions when STAFF_MANAGE is not organization-wide", async () => {
    as(["STAFF_VIEW", "STAFF_MANAGE"], ["STAFF_VIEW"]);
    renderWithProviders(<StaffListPage />);
    await screen.findByText("Pat Other");
    expect(screen.queryByRole("button", { name: /new staff/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /deactivate/i })).not.toBeInTheDocument();
  });

  it("disables Deactivate on the signed-in user's own row", async () => {
    as(["STAFF_VIEW", "STAFF_MANAGE"]);
    renderWithProviders(<StaffListPage />);
    await screen.findByText("Admin Me");
    expect(within(rowOf("Admin Me")).getByRole("button", { name: /deactivate/i })).toBeDisabled();
    expect(within(rowOf("Pat Other")).getByRole("button", { name: /deactivate/i })).toBeEnabled();
  });

  it("deactivates another person and reactivates an inactive one", async () => {
    as(["STAFF_VIEW", "STAFF_MANAGE"]);
    renderWithProviders(<StaffListPage />);
    await screen.findByText("Pat Other");
    await userEvent.click(within(rowOf("Pat Other")).getByRole("button", { name: /deactivate/i }));
    await waitFor(() => expect(deactivate).toHaveBeenCalledWith("p2"));
    await userEvent.click(within(rowOf("Gone Person")).getByRole("button", { name: /^activate/i }));
    await waitFor(() => expect(activate).toHaveBeenCalledWith("p3"));
  });
});
