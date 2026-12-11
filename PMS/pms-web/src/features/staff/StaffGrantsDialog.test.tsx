import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const grants = vi.fn();
const createGrant = vi.fn();
const revokeGrant = vi.fn();
vi.mock("./api", () => ({
  staffApi: { grants: (id: string) => grants(id), createGrant: (id: string, v: unknown) => createGrant(id, v), revokeGrant: (id: string, g: string) => revokeGrant(id, g) },
}));
vi.mock("../roles/api", () => ({
  rolesApi: { list: vi.fn().mockResolvedValue([{ id: "r1", code: "VIEWER", name: "Viewer", permissions: ["ORG_VIEW"] }, { id: "r2", code: "FACTORY_MANAGER", name: "Factory manager", permissions: ["ORG_VIEW"] }]) },
}));
vi.mock("../org/api", () => ({
  orgApi: {
    legalEntities: vi.fn().mockResolvedValue([{ id: "le1", code: "LE1", name: "Legal One", active: true }]),
    factories: vi.fn().mockResolvedValue([{ id: "f1", code: "F1", name: "Plant One", legalEntityId: "le1", timezone: "UTC", active: true }]),
    warehouses: vi.fn().mockResolvedValue([{ id: "w1", factoryId: "f1", code: "RM", name: "Raw store", type: "RAW", active: true }]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import StaffGrantsDialog from "./StaffGrantsDialog";

const staff = { id: "p2", issuer: "i", subject: "s2", fullName: "Pat Other", email: null, status: "ACTIVE" as const };
const day = 86_400_000;
const iso = (offset: number) => new Date(Date.now() + offset).toISOString();

function open() { renderWithProviders(<StaffGrantsDialog staff={staff} open onClose={() => {}} />); }
async function pick(label: RegExp, option: string | RegExp) {
  await userEvent.click(screen.getByRole("combobox", { name: label }));
  await userEvent.click(await screen.findByRole("option", { name: option }));
}

describe("StaffGrantsDialog", () => {
  beforeEach(() => {
    useAuthStore.setState({ profile: { id: "me", fullName: "Admin", permissions: ["STAFF_VIEW", "SCOPE_GRANT"], orgWidePermissions: ["STAFF_VIEW", "SCOPE_GRANT"], grants: [] }, loaded: true });
    grants.mockReset().mockResolvedValue([
      { id: "g1", staffProfileId: "p2", roleCode: "VIEWER", scopeType: "FACTORY", scopeId: "f1", scopeName: "Plant One", validFrom: null, validTo: null, revokedAt: null },
      { id: "g2", staffProfileId: "p2", roleCode: "VIEWER", scopeType: "ORG", scopeId: null, scopeName: null, validFrom: null, validTo: null, revokedAt: iso(-day) },
      { id: "g3", staffProfileId: "p2", roleCode: "VIEWER", scopeType: "WAREHOUSE", scopeId: "w1", scopeName: "Raw store", validFrom: iso(-3 * day), validTo: iso(-2 * day), revokedAt: null },
    ]);
    createGrant.mockReset().mockResolvedValue({ id: "g9" });
    revokeGrant.mockReset().mockResolvedValue(undefined);
  });

  it("labels grants as active, revoked or expired and offers Revoke only for the active one", async () => {
    open();
    await screen.findByText("Plant One");
    const row = (text: string) => screen.getByText(text).closest("tr") as HTMLElement;
    expect(within(row("Plant One")).getByText(/^active$/i)).toBeInTheDocument();
    expect(within(row("Plant One")).getByRole("button", { name: /revoke/i })).toBeInTheDocument();
    expect(within(row("Whole organization")).getByText(/revoked/i)).toBeInTheDocument();
    expect(within(row("Whole organization")).queryByRole("button", { name: /revoke/i })).not.toBeInTheDocument();
    expect(within(row("Raw store")).getByText(/expired/i)).toBeInTheDocument();
    expect(within(row("Raw store")).queryByRole("button", { name: /revoke/i })).not.toBeInTheDocument();
  });

  it("revokes an active grant", async () => {
    open();
    await screen.findByText("Plant One");
    await userEvent.click(within(screen.getByText("Plant One").closest("tr") as HTMLElement).getByRole("button", { name: /revoke/i }));
    await waitFor(() => expect(revokeGrant).toHaveBeenCalledWith("p2", "g1"));
  });

  it("hides the scope target for ORG and submits without a scope id", async () => {
    open();
    await screen.findByText("Plant One");
    await pick(/^role/i, "VIEWER");
    await pick(/scope type/i, "ORG");
    expect(screen.queryByRole("combobox", { name: /scope target/i })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /add grant/i }));
    await waitFor(() => expect(createGrant).toHaveBeenCalledWith("p2", expect.objectContaining({ roleCode: "VIEWER", scopeType: "ORG", scopeId: null })));
  });

  it("requires a target for non-ORG scopes, then submits the chosen factory", async () => {
    open();
    await screen.findByText("Plant One");
    await pick(/^role/i, "FACTORY_MANAGER");
    await pick(/scope type/i, "FACTORY");
    await userEvent.click(screen.getByRole("button", { name: /add grant/i }));
    expect(await screen.findByText(/select a scope target/i)).toBeInTheDocument();
    expect(createGrant).not.toHaveBeenCalled();
    await pick(/scope target/i, /F1/);
    await userEvent.click(screen.getByRole("button", { name: /add grant/i }));
    await waitFor(() => expect(createGrant).toHaveBeenCalledWith("p2", expect.objectContaining({ roleCode: "FACTORY_MANAGER", scopeType: "FACTORY", scopeId: "f1" })));
  });

  it("does not offer grant management without SCOPE_GRANT", async () => {
    useAuthStore.setState({ profile: { id: "me", fullName: "Admin", permissions: ["STAFF_VIEW", "SCOPE_GRANT"], orgWidePermissions: ["STAFF_VIEW"], grants: [] }, loaded: true });
    open();
    await screen.findByText("Plant One");
    expect(screen.queryByRole("button", { name: /add grant/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /revoke/i })).not.toBeInTheDocument();
  });
});
