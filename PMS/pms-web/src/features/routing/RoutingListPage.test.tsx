import { screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

const list = vi.fn();
vi.mock("./api", () => ({ routingApi: { list: (p: unknown) => list(p), create: vi.fn() } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import RoutingListPage from "./RoutingListPage";

function as(permissions: string[], orgWide: string[]) {
  useAuthStore.setState({ profile: { id: "u", fullName: "U", permissions, orgWidePermissions: orgWide, grants: [] }, loaded: true });
}

describe("RoutingListPage", () => {
  beforeEach(() => {
    list.mockReset().mockResolvedValue([
      { id: "r1", itemId: "i1", itemCode: "TABLE-01", itemName: "Dining table", status: "ACTIVE", currentVersionNo: 2, openVersionNo: 3, openVersionStatus: "IN_REVIEW" },
      { id: "r2", itemId: "i2", itemCode: "CHAIR-01", itemName: "Chair", status: "ACTIVE", currentVersionNo: null, openVersionNo: 1, openVersionStatus: "DRAFT" },
    ]);
  });

  it("lists routings with approved version and work in progress, linking to the detail page", async () => {
    as(["ROUTING_VIEW"], []);
    renderWithProviders(<RoutingListPage />);
    const row = (await screen.findByText("TABLE-01")).closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("v2");
    expect(row).toHaveTextContent(/v3 in review/i);
    expect(screen.getByRole("link", { name: "TABLE-01" })).toHaveAttribute("href", "/routing/r1");
    expect(screen.getByText("CHAIR-01").closest("tr") as HTMLElement).toHaveTextContent("None");
  });

  it("shows New routing only with organization-wide ROUTING_MANAGE", async () => {
    as(["ROUTING_VIEW", "ROUTING_MANAGE"], []);
    const first = renderWithProviders(<RoutingListPage />);
    await screen.findByText("TABLE-01");
    expect(screen.queryByRole("button", { name: /new routing/i })).not.toBeInTheDocument();
    first.unmount();
    as(["ROUTING_VIEW", "ROUTING_MANAGE"], ["ROUTING_MANAGE"]);
    renderWithProviders(<RoutingListPage />);
    expect(await screen.findByRole("button", { name: /new routing/i })).toBeInTheDocument();
  });
});
