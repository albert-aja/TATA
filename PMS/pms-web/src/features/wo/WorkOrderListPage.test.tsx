import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const list = vi.fn();
vi.mock("./api", () => ({ woApi: { list: (p: unknown) => list(p), create: vi.fn() } }));
vi.mock("../org/api", () => ({ orgApi: { factories: vi.fn().mockResolvedValue([{ id: "fa", code: "FA", name: "Factory A", legalEntityId: "le", timezone: "UTC", active: true }]), warehousesOfFactory: vi.fn().mockResolvedValue([]) } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import WorkOrderListPage from "./WorkOrderListPage";

function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "u", fullName: "U", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}

describe("WorkOrderListPage", () => {
  beforeEach(() => {
    list.mockReset().mockResolvedValue([
      { id: "w1", no: "WO/FA/12/2026/0001", factoryId: "fa", itemId: "i1", itemCode: "TABLE-01", itemName: "Dining table", plannedQty: 100, uom: "PCS", status: "RELEASED", plannedStart: "2026-12-20", priority: 3, createdAt: "2026-12-12T00:00:00Z" },
      { id: "w2", no: "WO/FA/12/2026/0002", factoryId: "fa", itemId: "i2", itemCode: "CHAIR-01", itemName: "Chair", plannedQty: 5, uom: "PCS", status: "ON_HOLD", plannedStart: null, priority: 5, createdAt: "2026-12-12T00:00:00Z" },
    ]);
  });

  it("lists work orders with status and links to the detail page", async () => {
    as(["WO_VIEW"]);
    renderWithProviders(<WorkOrderListPage />);
    const row = (await screen.findByText("WO/FA/12/2026/0001")).closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("TABLE-01");
    expect(row).toHaveTextContent("100 PCS");
    expect(row).toHaveTextContent("Released");
    expect(screen.getByRole("link", { name: "WO/FA/12/2026/0001" })).toHaveAttribute("href", "/work-orders/w1");
    expect(screen.getByText("WO/FA/12/2026/0002").closest("tr") as HTMLElement).toHaveTextContent("On hold");
  });

  it("shows New work order only with WO_MANAGE", async () => {
    as(["WO_VIEW"]);
    const first = renderWithProviders(<WorkOrderListPage />);
    await screen.findByText("WO/FA/12/2026/0001");
    expect(screen.queryByRole("button", { name: /new work order/i })).not.toBeInTheDocument();
    first.unmount();
    as(["WO_VIEW", "WO_MANAGE"]);
    renderWithProviders(<WorkOrderListPage />);
    expect(await screen.findByRole("button", { name: /new work order/i })).toBeInTheDocument();
  });

  it("passes the status filter to the API", async () => {
    as(["WO_VIEW"]);
    renderWithProviders(<WorkOrderListPage />);
    await screen.findByText("WO/FA/12/2026/0001");
    await userEvent.click(screen.getByLabelText("Status"));
    await userEvent.click(await screen.findByRole("option", { name: "On hold" }));
    await vi.waitFor(() => expect(list).toHaveBeenLastCalledWith(expect.objectContaining({ status: "ON_HOLD" })));
  });
});
