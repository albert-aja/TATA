import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const stock = vi.fn();
const reconcile = vi.fn();
vi.mock("./api", () => ({ inventoryApi: { stock: (p: unknown) => stock(p), reconcile: (f: string) => reconcile(f) } }));
const warehousesOfFactory = vi.fn();
vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([
      { id: "fa", code: "FA", name: "Plant A", legalEntityId: "le", timezone: "UTC", active: true },
      { id: "fb", code: "FB", name: "Plant B", legalEntityId: "le", timezone: "UTC", active: true },
    ]),
    warehousesOfFactory: (id: string) => warehousesOfFactory(id),
  },
}));
vi.mock("../items/api", () => ({
  itemsApi: { list: vi.fn().mockResolvedValue([{ id: "i1", code: "TV-1", name: "Television" }, { id: "i2", code: "STEEL-1", name: "Steel sheet" }]) },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import StockPage from "./StockPage";

const rows = [
  { factoryId: "fa", warehouseId: "wa", binId: null, itemId: "i1", itemCode: "TV-1", itemName: "Television", baseUom: "PCS", lotId: "l1", lotNo: "LOT-9",
    expiresAt: "2027-01-31T00:00:00Z", inventoryClass: "FG", qtyOnHand: 12.5, qtyReserved: 2.5, qtyAvailable: 10 },
  { factoryId: "fa", warehouseId: "wa", binId: null, itemId: "i2", itemCode: "STEEL-1", itemName: "Steel sheet", baseUom: "KG", lotId: null, lotNo: null,
    expiresAt: null, inventoryClass: "RAW", qtyOnHand: 40 },
];

async function pick(label: RegExp, option: string | RegExp) {
  await userEvent.click(screen.getByRole("combobox", { name: label }));
  await userEvent.click(await screen.findByRole("option", { name: option }));
}

describe("StockPage", () => {
  beforeEach(() => {
    stock.mockReset().mockResolvedValue(rows);
    reconcile.mockReset().mockResolvedValue([]);
    warehousesOfFactory.mockReset().mockImplementation(async (id: string) =>
      id === "fa" ? [{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }] : [{ id: "wb", factoryId: "fb", code: "FG", name: "Finished store", type: "FG", active: true }]);
    useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions: ["INV_VIEW"], orgWidePermissions: [], grants: [] }, loaded: true });
  });

  it("shows stock with lot, expiry, class and quantity in the base unit", async () => {
    renderWithProviders(<StockPage />);
    const tv = (await screen.findByText("Television")).closest("tr") as HTMLElement;
    expect(tv).toHaveTextContent("LOT-9");
    expect(tv).toHaveTextContent("2027-01-31");
    expect(tv).toHaveTextContent("FG");
    expect(tv).toHaveTextContent("12.5");
    expect(tv).toHaveTextContent("2.5");
    expect(tv).toHaveTextContent("10");
    expect(tv).toHaveTextContent("PCS");
    expect((screen.getByText("Steel sheet").closest("tr") as HTMLElement)).toHaveTextContent("40");
  });

  it("passes the chosen filters to the API", async () => {
    renderWithProviders(<StockPage />);
    await screen.findByText("Television");
    await pick(/^factory/i, /FA/);
    await waitFor(() => expect(stock).toHaveBeenLastCalledWith(expect.objectContaining({ factoryId: "fa" })));
    await pick(/^warehouse/i, /RM/);
    await pick(/^item/i, /TV-1/);
    await pick(/class/i, "FG");
    await waitFor(() => expect(stock).toHaveBeenLastCalledWith(expect.objectContaining({ factoryId: "fa", warehouseId: "wa", itemId: "i1", inventoryClass: "FG" })));
  });

  it("reloads warehouses when the factory changes and clears the warehouse filter", async () => {
    renderWithProviders(<StockPage />);
    await screen.findByText("Television");
    await pick(/^factory/i, /FA/);
    await pick(/^warehouse/i, /RM/);
    await pick(/^factory/i, /FB/);
    await waitFor(() => expect(warehousesOfFactory).toHaveBeenCalledWith("fb"));
    await waitFor(() => expect(stock).toHaveBeenLastCalledWith(expect.not.objectContaining({ warehouseId: "wa" })));
    expect(screen.getByRole("combobox", { name: /^warehouse/i })).not.toHaveTextContent("RM");
  });

  it("shows an empty state", async () => {
    stock.mockResolvedValue([]);
    renderWithProviders(<StockPage />);
    expect(await screen.findByText(/no stock/i)).toBeInTheDocument();
  });

  it("needs a factory before reconciling and reports a clean result", async () => {
    renderWithProviders(<StockPage />);
    await screen.findByText("Television");
    expect(screen.getByRole("button", { name: /reconcile/i })).toBeDisabled();
    await pick(/^factory/i, /FA/);
    await userEvent.click(screen.getByRole("button", { name: /reconcile/i }));
    await waitFor(() => expect(reconcile).toHaveBeenCalledWith("fa"));
    expect(await screen.findByText(/no mismatches/i)).toBeInTheDocument();
  });

  it("lists mismatches with the item and both quantities", async () => {
    reconcile.mockResolvedValue([{ warehouseId: "wa", binId: null, itemId: "i1", lotId: null, inventoryClass: "FG", ledgerQty: 5, balanceQty: 6 }]);
    renderWithProviders(<StockPage />);
    await screen.findByText("Television");
    await pick(/^factory/i, /FA/);
    await userEvent.click(screen.getByRole("button", { name: /reconcile/i }));
    const alert = await screen.findByRole("alert");
    expect(within(alert).getByText(/TV-1/)).toBeInTheDocument();
    expect(alert).toHaveTextContent("5");
    expect(alert).toHaveTextContent("6");
  });
});
