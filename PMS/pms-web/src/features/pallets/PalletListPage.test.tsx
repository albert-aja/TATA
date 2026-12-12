import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const pallets = vi.fn();
const createPallet = vi.fn();
vi.mock("./api", () => ({ palletsApi: { pallets: (p: unknown) => pallets(p), createPallet: (i: unknown, k?: string) => createPallet(i, k) } }));
vi.mock("../org/api", () => ({
  orgApi: {
    warehouses: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]),
    bins: vi.fn().mockResolvedValue([{ id: "b1", warehouseId: "wa", code: "R1-A", active: true }]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import PalletListPage from "./PalletListPage";

const rows = [
  { id: "p1", code: "006141410000000011", factoryId: "fa", warehouseId: "wa", binId: "b1", status: "OPEN", contentCount: 2, createdAt: "2026-12-11T08:00:00Z" },
  { id: "p2", code: "006141410000000028", factoryId: "fa", warehouseId: "wa", binId: null, status: "CLOSED", contentCount: 0, createdAt: "2026-12-12T08:00:00Z" },
];
function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "me", fullName: "A", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}

describe("PalletListPage", () => {
  beforeEach(() => {
    pallets.mockReset().mockResolvedValue(rows);
    createPallet.mockReset().mockResolvedValue({ id: "p9" });
    as(["INV_VIEW"]);
  });

  it("lists pallets with warehouse, status and a link to each", async () => {
    renderWithProviders(<PalletListPage />);
    const link = await screen.findByRole("link", { name: "006141410000000011" });
    expect(link).toHaveAttribute("href", "/warehouse/pallets/p1");
    const row = link.closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("RM");
    expect(row).toHaveTextContent(/open/i);
    expect(row).toHaveTextContent("2");
  });

  it("filters by status and by a code fragment", async () => {
    renderWithProviders(<PalletListPage />);
    await screen.findByText("006141410000000011");
    await userEvent.click(screen.getByRole("combobox", { name: /status/i }));
    await userEvent.click(await screen.findByRole("option", { name: /^closed$/i }));
    await waitFor(() => expect(pallets).toHaveBeenLastCalledWith(expect.objectContaining({ status: "CLOSED" })));
    await userEvent.type(screen.getByLabelText(/pallet code/i), "0028");
    await waitFor(() => expect(pallets).toHaveBeenLastCalledWith(expect.objectContaining({ status: "CLOSED", code: "0028" })));
  });

  it("offers New pallet only with INV_PALLET", async () => {
    renderWithProviders(<PalletListPage />);
    await screen.findByText("006141410000000011");
    expect(screen.queryByRole("button", { name: /new pallet/i })).not.toBeInTheDocument();
  });

  it("creates a pallet in a warehouse and bin, sending an idempotency key, and opens it", async () => {
    as(["INV_VIEW", "INV_PALLET"]);
    renderWithProviders(<PalletListPage />, { path: "/warehouse/pallets", url: "/warehouse/pallets" });
    await userEvent.click(await screen.findByRole("button", { name: /new pallet/i }));
    await userEvent.click(screen.getByRole("button", { name: /^create$/i }));
    expect(await screen.findByText(/select a warehouse/i)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("combobox", { name: /^warehouse$/i }));
    await userEvent.click(await screen.findByRole("option", { name: /RM/ }));
    await userEvent.click(screen.getByRole("combobox", { name: /^bin$/i }));
    await userEvent.click(await screen.findByRole("option", { name: /R1-A/ }));
    await userEvent.click(screen.getByRole("button", { name: /^create$/i }));
    await waitFor(() => expect(createPallet).toHaveBeenCalledWith({ warehouseId: "wa", binId: "b1" }, expect.stringMatching(/^[0-9a-f-]{36}$/)));
    expect(await screen.findByText("elsewhere")).toBeInTheDocument(); // navigated to the new pallet
  });

  it("shows an empty state", async () => {
    pallets.mockResolvedValue([]);
    renderWithProviders(<PalletListPage />);
    expect(await screen.findByText(/no pallets/i)).toBeInTheDocument();
  });
});
