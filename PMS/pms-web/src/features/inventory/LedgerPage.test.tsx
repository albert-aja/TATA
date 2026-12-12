import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const ledger = vi.fn();
vi.mock("./api", () => ({ inventoryApi: { ledger: (p: unknown) => ledger(p) } }));
vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([{ id: "fa", code: "FA", name: "Plant A", legalEntityId: "le", timezone: "UTC", active: true }]),
    warehousesOfFactory: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]),
  },
}));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([{ id: "i1", code: "TV-1", name: "Television" }]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import LedgerPage from "./LedgerPage";

const row = (over: object) => ({
  id: "x", occurredAt: "2026-12-11T08:30:00Z", warehouseId: "wa", binId: null, itemId: "i1", itemCode: "TV-1", lotId: null, lotNo: null, inventoryClass: "FG",
  movementKind: "ADJUST_IN", qtyDelta: 5, uom: "PCS", qtyDeltaBase: 5, sourceDocType: "ADJUSTMENT", sourceDocId: "d1", reversesLedgerId: null, serials: [], ...over,
});

async function loadedRows() {
  await screen.findByText("LOT-1");
  return screen.getAllByRole("row");
}

async function pick(label: RegExp, option: string | RegExp) {
  await userEvent.click(screen.getByRole("combobox", { name: label }));
  await userEvent.click(await screen.findByRole("option", { name: option }));
}

describe("LedgerPage", () => {
  beforeEach(() => {
    ledger.mockReset().mockResolvedValue([
      row({ id: "a", movementKind: "ADJUST_IN", qtyDelta: 5, lotNo: "LOT-1" }),
      row({ id: "b", movementKind: "ADJUST_OUT", qtyDelta: -3, qtyDeltaBase: -3 }),
      row({ id: "c", movementKind: "ADJUST_OUT", qtyDelta: -2, qtyDeltaBase: -2, serials: ["SN-A", "SN-B"] }),
      row({ id: "d", movementKind: "ADJUST_IN", qtyDelta: 2, qtyDeltaBase: 2, reversesLedgerId: "c" }),
      row({ id: "e", movementKind: "ADJUST_IN", qtyDelta: 2, uom: "CTN", qtyDeltaBase: 24, sourceDocType: "TEST" }),
    ]);
  });

  it("shows signed quantities, movement kinds and lots", async () => {
    renderWithProviders(<LedgerPage />);
    const rows = await loadedRows();
    const text = rows.map((r) => r.textContent ?? "");
    expect(text.some((t) => t.includes("+5") && t.includes("ADJUST_IN") && t.includes("LOT-1"))).toBe(true);
    expect(text.some((t) => t.includes("-3") && t.includes("ADJUST_OUT"))).toBe(true);
  });

  it("shows the base quantity when the entered unit differs", async () => {
    renderWithProviders(<LedgerPage />);
    const carton = (await loadedRows()).find((r) => r.textContent?.includes("CTN")) as HTMLElement;
    expect(carton).toHaveTextContent("+2");
    expect(carton).toHaveTextContent("24");
  });

  it("expands serial numbers on demand", async () => {
    renderWithProviders(<LedgerPage />);
    const serialRow = (await loadedRows()).find((r) => r.textContent?.includes("2 serials")) as HTMLElement;
    expect(screen.queryByText(/SN-A/)).not.toBeInTheDocument();
    await userEvent.click(within(serialRow).getByRole("button", { name: /2 serials/i }));
    expect(await screen.findByText(/SN-A, SN-B/)).toBeInTheDocument();
  });

  it("marks reversal entries", async () => {
    renderWithProviders(<LedgerPage />);
    const reversal = (await loadedRows()).filter((r) => r.textContent?.includes("Reversal"));
    expect(reversal).toHaveLength(1);
  });

  it("passes limit, date range and the other filters to the API", async () => {
    renderWithProviders(<LedgerPage />);
    await loadedRows();
    expect(ledger).toHaveBeenLastCalledWith(expect.objectContaining({ limit: 100 }));
    await pick(/^limit/i, "250");
    await waitFor(() => expect(ledger).toHaveBeenLastCalledWith(expect.objectContaining({ limit: 250 })));
    await userEvent.type(screen.getByLabelText(/^from/i), "2026-12-01");
    await userEvent.type(screen.getByLabelText(/^to/i), "2026-12-31");
    await waitFor(() => expect(ledger).toHaveBeenLastCalledWith(expect.objectContaining({ from: "2026-12-01T00:00:00.000Z", to: "2026-12-31T23:59:59.999Z" })));
    await pick(/^factory/i, /FA/);
    await pick(/^warehouse/i, /RM/);
    await pick(/^item/i, /TV-1/);
    await waitFor(() => expect(ledger).toHaveBeenLastCalledWith(expect.objectContaining({ factoryId: "fa", warehouseId: "wa", itemId: "i1", limit: 250 })));
  });

  it("shows an empty state", async () => {
    ledger.mockResolvedValue([]);
    renderWithProviders(<LedgerPage />);
    expect(await screen.findByText(/no movements/i)).toBeInTheDocument();
  });
});
