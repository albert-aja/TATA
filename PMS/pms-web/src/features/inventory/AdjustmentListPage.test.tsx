import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const adjustments = vi.fn();
vi.mock("./api", () => ({ inventoryApi: { adjustments: (p: unknown) => adjustments(p), createAdjustment: vi.fn(), updateAdjustment: vi.fn() } }));
vi.mock("../org/api", () => ({
  orgApi: {
    warehouses: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]),
    bins: vi.fn().mockResolvedValue([]),
  },
}));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import AdjustmentListPage from "./AdjustmentListPage";

const rows = [
  { id: "a1", no: "ADJ/F1/12/2026/0001", factoryId: "fa", warehouseId: "wa", reason: "count", status: "SUBMITTED", createdBy: "u1", createdAt: "2026-12-11T08:00:00Z", lineCount: 2 },
  { id: "a2", no: "ADJ/F1/12/2026/0002", factoryId: "fa", warehouseId: "wa", reason: "loss", status: "POSTED", createdBy: "u1", createdAt: "2026-12-10T08:00:00Z", lineCount: 1 },
];

function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "me", fullName: "A", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}

describe("AdjustmentListPage", () => {
  beforeEach(() => {
    adjustments.mockReset().mockResolvedValue(rows);
    as(["INV_VIEW"]);
  });

  it("lists adjustments with status chips and links to the detail page", async () => {
    renderWithProviders(<AdjustmentListPage />);
    const link = await screen.findByRole("link", { name: "ADJ/F1/12/2026/0001" });
    expect(link).toHaveAttribute("href", "/warehouse/adjustments/a1");
    expect((link.closest("tr") as HTMLElement)).toHaveTextContent(/submitted/i);
    expect((screen.getByText("ADJ/F1/12/2026/0002").closest("tr") as HTMLElement)).toHaveTextContent(/posted/i);
  });

  it("filters by status", async () => {
    renderWithProviders(<AdjustmentListPage />);
    await screen.findByText("ADJ/F1/12/2026/0001");
    await userEvent.click(screen.getByRole("combobox", { name: /status/i }));
    await userEvent.click(await screen.findByRole("option", { name: /submitted/i }));
    await waitFor(() => expect(adjustments).toHaveBeenLastCalledWith(expect.objectContaining({ status: "SUBMITTED" })));
  });

  it("offers New adjustment only to people who can create adjustments", async () => {
    renderWithProviders(<AdjustmentListPage />);
    await screen.findByText("ADJ/F1/12/2026/0001");
    expect(screen.queryByRole("button", { name: /new adjustment/i })).not.toBeInTheDocument();
  });

  it("shows New adjustment with INV_ADJUST", async () => {
    as(["INV_VIEW", "INV_ADJUST"]);
    renderWithProviders(<AdjustmentListPage />);
    expect(await screen.findByRole("button", { name: /new adjustment/i })).toBeInTheDocument();
  });

  it("shows an empty state", async () => {
    adjustments.mockResolvedValue([]);
    renderWithProviders(<AdjustmentListPage />);
    expect(await screen.findByText(/no adjustments/i)).toBeInTheDocument();
  });
});
