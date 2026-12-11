import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const factories = vi.fn();
const legalEntities = vi.fn();
const createLegalEntity = vi.fn();
vi.mock("./api", () => ({
  orgApi: { factories: () => factories(), legalEntities: () => legalEntities(), createLegalEntity: (v: unknown) => createLegalEntity(v), createFactory: vi.fn() },
}));

import { useAuthStore } from "../../store/authStore";
import FactoryListPage from "./FactoryListPage";
import { renderWithProviders } from "../../test/renderWithProviders";

const rows = [
  { id: "f1", code: "F1", name: "Plant One", legalEntityId: "le1", timezone: "UTC", active: true },
  { id: "f2", code: "F2", name: "Plant Two", legalEntityId: "le1", timezone: "UTC", active: true },
];

function as(permissions: string[], orgWide: string[] = permissions) {
  useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions, orgWidePermissions: orgWide, grants: [] }, loaded: true });
}

describe("FactoryListPage", () => {
  beforeEach(() => {
    factories.mockResolvedValue(rows);
    legalEntities.mockResolvedValue([{ id: "le1", code: "LE1", name: "Legal One", active: true }]);
    createLegalEntity.mockReset().mockResolvedValue({ id: "le2" });
  });

  it("lists factories with links to their detail pages", async () => {
    as(["ORG_VIEW"]);
    renderWithProviders(<FactoryListPage />);
    const link = await screen.findByRole("link", { name: /Plant One/ });
    expect(link).toHaveAttribute("href", "/admin/factories/f1");
    expect(screen.getByText("Plant Two")).toBeInTheDocument();
  });

  it("hides creation buttons without ORG_MANAGE", async () => {
    as(["ORG_VIEW"]);
    renderWithProviders(<FactoryListPage />);
    await screen.findByText("Plant One");
    expect(screen.queryByRole("button", { name: /new factory/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /new legal entity/i })).not.toBeInTheDocument();
  });

  it("hides creation buttons when ORG_MANAGE is held only for one factory", async () => {
    as(["ORG_VIEW", "ORG_MANAGE"], []);
    renderWithProviders(<FactoryListPage />);
    await screen.findByText("Plant One");
    expect(screen.queryByRole("button", { name: /new factory/i })).not.toBeInTheDocument();
  });

  it("shows creation buttons with ORG_MANAGE and creates a legal entity", async () => {
    as(["ORG_VIEW", "ORG_MANAGE"]);
    renderWithProviders(<FactoryListPage />);
    expect(await screen.findByRole("button", { name: /new factory/i })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /new legal entity/i }));
    await userEvent.type(screen.getByLabelText(/^code/i), "LE2");
    await userEvent.type(screen.getByLabelText(/^name/i), "Second Entity");
    await userEvent.click(screen.getByRole("button", { name: /create/i }));
    await waitFor(() => expect(createLegalEntity).toHaveBeenCalledWith(expect.objectContaining({ code: "LE2", name: "Second Entity" })));
  });

  it("shows an empty state when nothing is visible to the user", async () => {
    as(["ORG_VIEW"]);
    factories.mockResolvedValue([]);
    renderWithProviders(<FactoryListPage />);
    expect(await screen.findByText(/no factories/i)).toBeInTheDocument();
  });
});
