import { screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

const list = vi.fn();
vi.mock("./api", () => ({ bomApi: { list: (p: unknown) => list(p), create: vi.fn() } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import BomListPage from "./BomListPage";

function as(permissions: string[], orgWide: string[]) {
  useAuthStore.setState({ profile: { id: "u", fullName: "U", permissions, orgWidePermissions: orgWide, grants: [] }, loaded: true });
}

describe("BomListPage", () => {
  beforeEach(() => {
    list.mockReset().mockResolvedValue([
      { id: "b1", itemId: "i1", itemCode: "TABLE-01", itemName: "Dining table", status: "ACTIVE", currentVersionNo: 2, openVersionNo: 3, openVersionStatus: "IN_REVIEW" },
      { id: "b2", itemId: "i2", itemCode: "CHAIR-01", itemName: "Chair", status: "ACTIVE", currentVersionNo: null, openVersionNo: 1, openVersionStatus: "DRAFT" },
    ]);
  });

  it("lists BOMs with approved version and work in progress, linking to the detail page", async () => {
    as(["BOM_VIEW"], []);
    renderWithProviders(<BomListPage />);
    const row = (await screen.findByText("TABLE-01")).closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("v2");
    expect(row).toHaveTextContent(/v3 in review/i);
    expect(screen.getByRole("link", { name: "TABLE-01" })).toHaveAttribute("href", "/bom/b1");
    expect((screen.getByText("CHAIR-01").closest("tr") as HTMLElement)).toHaveTextContent("None");
  });

  it("shows New BOM only with organization-wide BOM_MANAGE", async () => {
    as(["BOM_VIEW", "BOM_MANAGE"], []);
    const first = renderWithProviders(<BomListPage />);
    await screen.findByText("TABLE-01");
    expect(screen.queryByRole("button", { name: /new bom/i })).not.toBeInTheDocument();
    first.unmount();
    as(["BOM_VIEW", "BOM_MANAGE"], ["BOM_MANAGE"]);
    renderWithProviders(<BomListPage />);
    expect(await screen.findByRole("button", { name: /new bom/i })).toBeInTheDocument();
  });
});
