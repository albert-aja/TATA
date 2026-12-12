import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const receipts = vi.fn();
vi.mock("./api", () => ({ procurementApi: { receipts: (p: unknown) => receipts(p) } }));
vi.mock("../org/api", () => ({ orgApi: { warehouses: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import ReceiptListPage from "./ReceiptListPage";

const rows = [
  { id: "r1", no: "GRN/F1/12/2026/0001", factoryId: "fa", warehouseId: "wa", poId: "p1", supplierId: "s1", supplierCode: "ACME", status: "POSTED", lineCount: 2, createdAt: "2026-12-11T08:00:00Z" },
  { id: "r2", no: "GRN/F1/12/2026/0002", factoryId: "fa", warehouseId: "wa", poId: null, supplierId: "s1", supplierCode: "ACME", status: "DRAFT", lineCount: 1, createdAt: "2026-12-12T08:00:00Z" },
];
function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "me", fullName: "A", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}

describe("ReceiptListPage", () => {
  beforeEach(() => {
    receipts.mockReset().mockResolvedValue(rows);
    as(["PROC_VIEW"]);
  });

  it("lists receipts with warehouse, supplier, status and links", async () => {
    renderWithProviders(<ReceiptListPage />);
    const link = await screen.findByRole("link", { name: "GRN/F1/12/2026/0001" });
    expect(link).toHaveAttribute("href", "/procurement/receipts/r1");
    const row = link.closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("RM");
    expect(row).toHaveTextContent("ACME");
    expect(row).toHaveTextContent(/posted/i);
  });

  it("filters by status", async () => {
    renderWithProviders(<ReceiptListPage />);
    await screen.findByText("GRN/F1/12/2026/0001");
    await userEvent.click(screen.getByRole("combobox", { name: /status/i }));
    await userEvent.click(await screen.findByRole("option", { name: /^draft$/i }));
    await waitFor(() => expect(receipts).toHaveBeenLastCalledWith(expect.objectContaining({ status: "DRAFT" })));
  });

  it("offers New goods receipt only with INV_RECEIVE", async () => {
    renderWithProviders(<ReceiptListPage />);
    await screen.findByText("GRN/F1/12/2026/0001");
    expect(screen.queryByRole("link", { name: /new goods receipt/i })).not.toBeInTheDocument();
  });

  it("links to the new receipt form with INV_RECEIVE and shows an empty state", async () => {
    as(["PROC_VIEW", "INV_RECEIVE"]);
    receipts.mockResolvedValue([]);
    renderWithProviders(<ReceiptListPage />);
    expect(await screen.findByRole("link", { name: /new goods receipt/i })).toHaveAttribute("href", "/procurement/receipts/new");
    expect(await screen.findByText(/no goods receipts/i)).toBeInTheDocument();
  });
});
