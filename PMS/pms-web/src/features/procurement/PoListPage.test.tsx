import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const purchaseOrders = vi.fn();
vi.mock("./api", () => ({
  procurementApi: {
    purchaseOrders: (p: unknown) => purchaseOrders(p), createPo: vi.fn(), updatePo: vi.fn(),
    suppliers: vi.fn().mockResolvedValue([{ id: "s1", code: "ACME", name: "Acme Ltd", contact: null, paymentTerms: null, active: true, version: 0 }]),
  },
}));
vi.mock("../org/api", () => ({ orgApi: { factories: vi.fn().mockResolvedValue([{ id: "fa", code: "F1", name: "Plant 1", legalEntityId: "le", timezone: "UTC", active: true }]) } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import PoListPage from "./PoListPage";

const rows = [
  { id: "p1", no: "PO/F1/12/2026/0001", factoryId: "fa", supplierId: "s1", supplierCode: "ACME", status: "APPROVED", expectedDate: "2026-12-20", lineCount: 2, createdAt: "2026-12-11T08:00:00Z" },
  { id: "p2", no: "PO/F1/12/2026/0002", factoryId: "fa", supplierId: "s1", supplierCode: "ACME", status: "DRAFT", expectedDate: null, lineCount: 1, createdAt: "2026-12-12T08:00:00Z" },
];
function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "me", fullName: "A", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}

describe("PoListPage", () => {
  beforeEach(() => {
    purchaseOrders.mockReset().mockResolvedValue(rows);
    as(["PROC_VIEW"]);
  });

  it("lists purchase orders with supplier, status and links", async () => {
    renderWithProviders(<PoListPage />);
    const link = await screen.findByRole("link", { name: "PO/F1/12/2026/0001" });
    expect(link).toHaveAttribute("href", "/procurement/purchase-orders/p1");
    const row = link.closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("ACME");
    expect(row).toHaveTextContent(/approved/i);
  });

  it("filters by status and supplier", async () => {
    renderWithProviders(<PoListPage />);
    await screen.findByText("PO/F1/12/2026/0001");
    await userEvent.click(screen.getByRole("combobox", { name: /status/i }));
    await userEvent.click(await screen.findByRole("option", { name: /^approved$/i }));
    await waitFor(() => expect(purchaseOrders).toHaveBeenLastCalledWith(expect.objectContaining({ status: "APPROVED" })));
    await userEvent.click(screen.getByRole("combobox", { name: /supplier/i }));
    await userEvent.click(await screen.findByRole("option", { name: /ACME/ }));
    await waitFor(() => expect(purchaseOrders).toHaveBeenLastCalledWith(expect.objectContaining({ status: "APPROVED", supplierId: "s1" })));
  });

  it("offers New purchase order only with PROC_MANAGE", async () => {
    renderWithProviders(<PoListPage />);
    await screen.findByText("PO/F1/12/2026/0001");
    expect(screen.queryByRole("button", { name: /new purchase order/i })).not.toBeInTheDocument();
  });

  it("shows New purchase order with PROC_MANAGE and an empty state", async () => {
    as(["PROC_VIEW", "PROC_MANAGE"]);
    purchaseOrders.mockResolvedValue([]);
    renderWithProviders(<PoListPage />);
    expect(await screen.findByRole("button", { name: /new purchase order/i })).toBeInTheDocument();
    expect(await screen.findByText(/no purchase orders/i)).toBeInTheDocument();
  });
});
