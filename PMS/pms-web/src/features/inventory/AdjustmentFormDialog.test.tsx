import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const createAdjustment = vi.fn();
const updateAdjustment = vi.fn();
vi.mock("./api", () => ({ inventoryApi: { createAdjustment: (v: unknown) => createAdjustment(v), updateAdjustment: (id: string, v: unknown) => updateAdjustment(id, v) } }));
vi.mock("../items/api", () => {
  const base = { categoryId: null, isPurchased: true, isManufactured: false, isSoldExternally: false, status: "ACTIVE", version: 0, kind: "RAW_MATERIAL" };
  return {
  itemsApi: {
    list: vi.fn().mockResolvedValue([
      { ...base, id: "i1", code: "BOLT", name: "Bolt", baseUom: "PCS", isLotTracked: false, isSerialTracked: false },
      { ...base, id: "i2", code: "RESIN", name: "Resin", baseUom: "KG", isLotTracked: true, isSerialTracked: false },
      { ...base, id: "i3", code: "TV", name: "Television", baseUom: "PCS", isLotTracked: false, isSerialTracked: true },
    ]),
    uoms: vi.fn().mockResolvedValue([{ code: "PCS", name: "Piece", dimension: "COUNT" }, { code: "KG", name: "Kilogram", dimension: "MASS" }]),
  },
  };
});
vi.mock("../org/api", () => ({
  orgApi: {
    warehouses: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]),
    bins: vi.fn().mockResolvedValue([{ id: "b1", warehouseId: "wa", code: "R1-A", active: true }]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import AdjustmentFormDialog from "./AdjustmentFormDialog";
import type { Adjustment } from "./types";

async function pick(scope: ReturnType<typeof within> | typeof screen, label: RegExp, option: string | RegExp) {
  await userEvent.click(scope.getByRole("combobox", { name: label }));
  await userEvent.click(await screen.findByRole("option", { name: option }));
}
const line = (n: number) => within(screen.getByRole("group", { name: `Line ${n}` }));

describe("AdjustmentFormDialog", () => {
  beforeEach(() => {
    createAdjustment.mockReset().mockResolvedValue({ id: "a1" });
    updateAdjustment.mockReset().mockResolvedValue({ id: "a1" });
  });

  it("requires a warehouse, a reason and a non-zero quantity", async () => {
    renderWithProviders(<AdjustmentFormDialog open onClose={() => {}} />);
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    expect(await screen.findByText(/select a warehouse/i)).toBeInTheDocument();
    expect(screen.getByText(/reason is required/i)).toBeInTheDocument();
    expect(screen.getByText(/select an item/i)).toBeInTheDocument();
    await userEvent.type(line(1).getByLabelText(/quantity/i), "0");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    expect(await screen.findByText(/must not be zero/i)).toBeInTheDocument();
    expect(createAdjustment).not.toHaveBeenCalled();
  });

  it("shows lot fields only for lot-tracked items and requires the lot number", async () => {
    renderWithProviders(<AdjustmentFormDialog open onClose={() => {}} />);
    await pick(line(1), /^item/i, /BOLT/);
    expect(line(1).queryByLabelText(/lot number/i)).not.toBeInTheDocument();
    await pick(line(1), /^item/i, /RESIN/);
    expect(await line(1).findByLabelText(/lot number/i)).toBeInTheDocument();
    await pick(screen, /^warehouse/i, /RM/);
    await userEvent.type(screen.getByLabelText(/^reason/i), "count");
    await userEvent.type(line(1).getByLabelText(/quantity/i), "4");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    expect(await screen.findByText(/lot number is required/i)).toBeInTheDocument();
    expect(createAdjustment).not.toHaveBeenCalled();
  });

  it("checks that serial numbers match a whole quantity", async () => {
    renderWithProviders(<AdjustmentFormDialog open onClose={() => {}} />);
    await pick(screen, /^warehouse/i, /RM/);
    await userEvent.type(screen.getByLabelText(/^reason/i), "count");
    await pick(line(1), /^item/i, /TV/);
    await userEvent.type(line(1).getByLabelText(/quantity/i), "2");
    await userEvent.type(line(1).getByLabelText(/serial numbers/i), "SN-1");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    expect(await screen.findByText(/enter 2 serial numbers/i)).toBeInTheDocument();
    await userEvent.clear(line(1).getByLabelText(/quantity/i));
    await userEvent.type(line(1).getByLabelText(/quantity/i), "1.5");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    expect(await screen.findByText(/whole number/i)).toBeInTheDocument();
    expect(createAdjustment).not.toHaveBeenCalled();
  });

  it("submits plain, lot-tracked and serial-tracked lines in the exact payload shape", async () => {
    const onClose = vi.fn();
    renderWithProviders(<AdjustmentFormDialog open onClose={onClose} />);
    await pick(screen, /^warehouse/i, /RM/);
    await userEvent.type(screen.getByLabelText(/^reason/i), "year-end count");
    await pick(line(1), /^item/i, /BOLT/);
    await pick(line(1), /^bin/i, /R1-A/);
    await userEvent.type(line(1).getByLabelText(/quantity/i), "-3");
    await userEvent.click(screen.getByRole("button", { name: /add line/i }));
    await pick(line(2), /^item/i, /RESIN/);
    await userEvent.type(line(2).getByLabelText(/quantity/i), "5");
    await userEvent.type(line(2).getByLabelText(/lot number/i), "LOT-7");
    await userEvent.click(screen.getByRole("button", { name: /add line/i }));
    await pick(line(3), /^item/i, /TV/);
    await userEvent.type(line(3).getByLabelText(/quantity/i), "2");
    await userEvent.type(line(3).getByLabelText(/serial numbers/i), "SN-1{enter}SN-2");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    await waitFor(() => expect(createAdjustment).toHaveBeenCalledTimes(1));
    expect(createAdjustment).toHaveBeenCalledWith({
      warehouseId: "wa", reason: "year-end count",
      lines: [
        { itemId: "i1", binId: "b1", lotNo: null, manufacturedAt: null, expiresAt: null, qtyDelta: -3, uom: "PCS", serials: [] },
        { itemId: "i2", binId: null, lotNo: "LOT-7", manufacturedAt: null, expiresAt: null, qtyDelta: 5, uom: "KG", serials: [] },
        { itemId: "i3", binId: null, lotNo: null, manufacturedAt: null, expiresAt: null, qtyDelta: 2, uom: "PCS", serials: ["SN-1", "SN-2"] },
      ],
    });
    await waitFor(() => expect(onClose).toHaveBeenCalled());
  });

  it("edits a draft: prefilled values go to the update call", async () => {
    const draft: Adjustment = {
      id: "a1", no: "ADJ/F/12/2026/0001", factoryId: "fa", warehouseId: "wa", reason: "first", status: "DRAFT", createdBy: "me", submittedBy: null, approvedBy: null,
      decidedAt: null, decisionNote: null, version: 1,
      lines: [{ lineNo: 1, itemId: "i1", itemCode: "BOLT", binId: null, lotNo: null, lotId: null, manufacturedAt: null, expiresAt: null, qtyDelta: 7, uom: "PCS", inventoryClass: "RAW", serials: [] }],
    };
    renderWithProviders(<AdjustmentFormDialog open onClose={() => {}} adjustment={draft} />);
    expect(await screen.findByDisplayValue("first")).toBeInTheDocument();
    expect(line(1).getByLabelText(/quantity/i)).toHaveValue(7);
    await userEvent.clear(screen.getByLabelText(/^reason/i));
    await userEvent.type(screen.getByLabelText(/^reason/i), "second");
    await userEvent.click(screen.getByRole("button", { name: /save/i }));
    await waitFor(() => expect(updateAdjustment).toHaveBeenCalledWith("a1", expect.objectContaining({ warehouseId: "wa", reason: "second" })));
  });
});
