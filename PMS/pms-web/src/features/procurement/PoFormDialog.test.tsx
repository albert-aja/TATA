import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const createPo = vi.fn();
vi.mock("./api", () => ({
  procurementApi: {
    createPo: (v: unknown) => createPo(v), updatePo: vi.fn(),
    suppliers: vi.fn().mockResolvedValue([{ id: "s1", code: "ACME", name: "Acme Ltd", contact: null, paymentTerms: null, active: true, version: 0 }]),
  },
}));
vi.mock("../org/api", () => ({ orgApi: { factories: vi.fn().mockResolvedValue([{ id: "fa", code: "F1", name: "Plant 1", legalEntityId: "le", timezone: "UTC", active: true }]) } }));
vi.mock("../items/api", () => {
  const base = { categoryId: null, isPurchased: true, isManufactured: false, isSoldExternally: false, status: "ACTIVE", version: 0, kind: "RAW_MATERIAL", isLotTracked: false, isSerialTracked: false };
  return {
    itemsApi: {
      list: vi.fn().mockResolvedValue([{ ...base, id: "i1", code: "STEEL", name: "Steel", baseUom: "KG" }, { ...base, id: "i2", code: "BOLT", name: "Bolt", baseUom: "PCS" }]),
      uoms: vi.fn().mockResolvedValue([{ code: "KG", name: "Kilogram", dimension: "MASS" }, { code: "PCS", name: "Piece", dimension: "COUNT" }, { code: "CTN", name: "Carton", dimension: "PACK" }]),
    },
  };
});

import { renderWithProviders } from "../../test/renderWithProviders";
import PoFormDialog from "./PoFormDialog";

async function pick(label: RegExp, option: RegExp, scope?: HTMLElement) {
  await userEvent.click(within(scope ?? document.body).getByRole("combobox", { name: label }));
  await userEvent.click(await screen.findByRole("option", { name: option }));
}

describe("PoFormDialog", () => {
  beforeEach(() => { createPo.mockReset().mockResolvedValue({ id: "p1" }); });

  it("validates required fields", async () => {
    renderWithProviders(<PoFormDialog open onClose={() => {}} />);
    await userEvent.click(await screen.findByRole("button", { name: /^create$/i }));
    expect(await screen.findByText(/select a factory/i)).toBeInTheDocument();
    expect(screen.getByText(/select a supplier/i)).toBeInTheDocument();
    expect(screen.getByText(/select an item/i)).toBeInTheDocument();
    expect(createPo).not.toHaveBeenCalled();
  });

  it("rejects a zero quantity and a currency that is not three letters", async () => {
    renderWithProviders(<PoFormDialog open onClose={() => {}} />);
    await pick(/factory/i, /F1/);
    await pick(/supplier/i, /ACME/);
    const line = screen.getByRole("group", { name: /line 1/i });
    await pick(/item/i, /STEEL/, line);
    await userEvent.type(within(line).getByLabelText(/quantity/i), "0");
    await userEvent.type(screen.getByLabelText(/currency/i), "ID");
    await userEvent.click(screen.getByRole("button", { name: /^create$/i }));
    expect(await screen.findByText(/greater than zero/i)).toBeInTheDocument();
    expect(screen.getByText(/three letters/i)).toBeInTheDocument();
    expect(createPo).not.toHaveBeenCalled();
  });

  it("sends the order with the item's base unit as the default unit and supports several lines", async () => {
    renderWithProviders(<PoFormDialog open onClose={() => {}} />);
    await pick(/factory/i, /F1/);
    await pick(/supplier/i, /ACME/);
    const l1 = screen.getByRole("group", { name: /line 1/i });
    await pick(/item/i, /STEEL/, l1);
    await userEvent.type(within(l1).getByLabelText(/quantity/i), "12.5");
    await userEvent.click(screen.getByRole("button", { name: /add line/i }));
    const l2 = screen.getByRole("group", { name: /line 2/i });
    await pick(/item/i, /BOLT/, l2);
    await userEvent.type(within(l2).getByLabelText(/quantity/i), "100");
    await pick(/unit/i, /CTN/, l2);
    await userEvent.type(screen.getByLabelText(/currency/i), "idr");
    await userEvent.click(screen.getByRole("button", { name: /^create$/i }));
    await waitFor(() => expect(createPo).toHaveBeenCalledWith(expect.objectContaining({
      factoryId: "fa", supplierId: "s1", currency: "IDR",
      lines: [{ itemId: "i1", qty: 12.5, uom: "KG" }, { itemId: "i2", qty: 100, uom: "CTN" }],
    })));
  });

  it("shows the server's message when the order is refused", async () => {
    createPo.mockRejectedValue({ response: { status: 422, data: { message: "Line 1: Item STEEL is not active in this factory" } } });
    renderWithProviders(<PoFormDialog open onClose={() => {}} />);
    await pick(/factory/i, /F1/);
    await pick(/supplier/i, /ACME/);
    const l1 = screen.getByRole("group", { name: /line 1/i });
    await pick(/item/i, /STEEL/, l1);
    await userEvent.type(within(l1).getByLabelText(/quantity/i), "3");
    await userEvent.click(screen.getByRole("button", { name: /^create$/i }));
    expect(await screen.findByText(/not active in this factory/i)).toBeInTheDocument();
  });
});
