import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const createReceipt = vi.fn();
const poForReceiving = vi.fn();
vi.mock("./api", () => ({
  procurementApi: {
    createReceipt: (v: unknown) => createReceipt(v), updateReceipt: vi.fn(), poForReceiving: (id: string) => poForReceiving(id), receipt: vi.fn(),
    suppliers: vi.fn().mockResolvedValue([{ id: "s1", code: "ACME", name: "Acme Ltd", contact: null, paymentTerms: null, active: true, version: 0 }]),
  },
}));
vi.mock("../org/api", () => ({
  orgApi: {
    warehouses: vi.fn().mockResolvedValue([
      { id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true },
      { id: "wb", factoryId: "fb", code: "XX", name: "Other plant", type: "RAW", active: true },
    ]),
    bins: vi.fn().mockResolvedValue([{ id: "b1", warehouseId: "wa", code: "R1-A", active: true }]),
  },
}));
vi.mock("../items/api", () => {
  const base = { categoryId: null, isPurchased: true, isManufactured: false, isSoldExternally: false, status: "ACTIVE", version: 0, kind: "RAW_MATERIAL" };
  return {
    itemsApi: {
      list: vi.fn().mockResolvedValue([
        { ...base, id: "i1", code: "STEEL", name: "Steel", baseUom: "KG", isLotTracked: true, isSerialTracked: false },
        { ...base, id: "i2", code: "MOTOR", name: "Motor", baseUom: "PCS", isLotTracked: false, isSerialTracked: true },
        { ...base, id: "i3", code: "BOLT", name: "Bolt", baseUom: "PCS", isLotTracked: false, isSerialTracked: false },
      ]),
      uoms: vi.fn().mockResolvedValue([{ code: "KG", name: "Kilogram", dimension: "MASS" }, { code: "PCS", name: "Piece", dimension: "COUNT" }]),
    },
  };
});

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import ReceiptFormPage from "./ReceiptFormPage";

// Open quantities come from the server exactly, in each item's base unit (the PO line may be ordered in a bigger unit).
const po = {
  id: "p1", no: "PO/F1/12/2026/0001", factoryId: "fa", supplierId: "s1", supplierCode: "ACME", status: "PARTIAL",
  lines: [
    { id: "l1", lineNo: 1, itemId: "i1", itemCode: "STEEL", itemName: "Steel", uom: "KG", qty: 10, openBase: 6, baseUom: "KG" },
    { id: "l2", lineNo: 2, itemId: "i2", itemCode: "MOTOR", itemName: "Motor", uom: "CTN", qty: 1, openBase: 2, baseUom: "PCS" },
    { id: "l3", lineNo: 3, itemId: "i3", itemCode: "BOLT", itemName: "Bolt", uom: "PCS", qty: 5, openBase: 0, baseUom: "PCS" },
  ],
};
const open = (url = "/procurement/receipts/new?poId=p1") => renderWithProviders(<ReceiptFormPage />, { path: "/procurement/receipts/new", url });

describe("ReceiptFormPage", () => {
  beforeEach(() => {
    createReceipt.mockReset().mockResolvedValue({ id: "r9" });
    poForReceiving.mockReset().mockResolvedValue(po);
    useAuthStore.setState({ profile: { id: "me", fullName: "A", permissions: ["PROC_VIEW", "INV_RECEIVE"], orgWidePermissions: [], grants: [] }, loaded: true });
  });

  it("prefills the lines that are still open from the purchase order", async () => {
    open();
    expect(await screen.findByText(/PO\/F1\/12\/2026\/0001/)).toBeInTheDocument();
    const l1 = await screen.findByRole("group", { name: /STEEL/ });
    expect(within(l1).getByLabelText(/quantity/i)).toHaveValue(6);
    const motor = screen.getByRole("group", { name: /MOTOR/ });
    expect(within(motor).getByLabelText(/quantity/i)).toHaveValue(2); // exact base quantity, not a rounded carton fraction
    expect(within(motor).getByRole("combobox", { name: /unit/i })).toHaveTextContent("PCS");
    expect(screen.queryByRole("group", { name: /BOLT/ })).not.toBeInTheDocument(); // fully received
  });

  it("offers only the warehouses of the order's factory", async () => {
    open();
    await screen.findByRole("group", { name: /STEEL/ });
    await userEvent.click(screen.getByRole("combobox", { name: /warehouse/i }));
    expect(await screen.findByRole("option", { name: /RM/ })).toBeInTheDocument();
    expect(screen.queryByRole("option", { name: /XX/ })).not.toBeInTheDocument();
  });

  it("asks for lot and serial details according to the item and counts serials against the quantity", async () => {
    open();
    const steel = await screen.findByRole("group", { name: /STEEL/ });
    const motor = screen.getByRole("group", { name: /MOTOR/ });
    expect(within(steel).getByLabelText(/lot number/i)).toBeInTheDocument();
    expect(within(steel).queryByLabelText(/serial numbers/i)).not.toBeInTheDocument();
    expect(within(motor).getByLabelText(/serial numbers/i)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("combobox", { name: /warehouse/i }));
    await userEvent.click(await screen.findByRole("option", { name: /RM/ }));
    await userEvent.type(within(motor).getByLabelText(/serial numbers/i), "SN-1");
    await userEvent.click(screen.getByRole("button", { name: /save draft/i }));
    expect(await screen.findByText(/lot number is required/i)).toBeInTheDocument();
    expect(screen.getByText(/enter 2 serial numbers/i)).toBeInTheDocument();
    expect(createReceipt).not.toHaveBeenCalled();
  });

  it("creates the draft with PO line references and navigates to it", async () => {
    open();
    const steel = await screen.findByRole("group", { name: /STEEL/ });
    const motor = screen.getByRole("group", { name: /MOTOR/ });
    await userEvent.click(screen.getByRole("combobox", { name: /warehouse/i }));
    await userEvent.click(await screen.findByRole("option", { name: /RM/ }));
    await userEvent.type(within(steel).getByLabelText(/lot number/i), "L-1");
    await userEvent.type(within(motor).getByLabelText(/serial numbers/i), "SN-1{enter}SN-2");
    await userEvent.type(screen.getByLabelText(/delivery note/i), "DN-77");
    await userEvent.click(screen.getByRole("button", { name: /save draft/i }));
    await waitFor(() => expect(createReceipt).toHaveBeenCalledWith(expect.objectContaining({
      warehouseId: "wa", poId: "p1", deliveryNoteNo: "DN-77",
      lines: [
        expect.objectContaining({ poLineId: "l1", itemId: "i1", qty: 6, uom: "KG", lotNo: "L-1", serials: [] }),
        expect.objectContaining({ poLineId: "l2", itemId: "i2", qty: 2, uom: "PCS", serials: ["SN-1", "SN-2"] }),
      ],
    })));
    expect(await screen.findByText("elsewhere")).toBeInTheDocument();
  });

  it("shows the server's message when the receipt is refused", async () => {
    createReceipt.mockRejectedValue({ response: { status: 422, data: { message: "Line 1: Receiving 7 KG exceeds the open quantity 6 KG" } } });
    open();
    const steel = await screen.findByRole("group", { name: /STEEL/ });
    const motor = screen.getByRole("group", { name: /MOTOR/ });
    await userEvent.click(screen.getByRole("combobox", { name: /warehouse/i }));
    await userEvent.click(await screen.findByRole("option", { name: /RM/ }));
    await userEvent.type(within(steel).getByLabelText(/lot number/i), "L-1");
    await userEvent.type(within(motor).getByLabelText(/serial numbers/i), "A{enter}B");
    await userEvent.click(screen.getByRole("button", { name: /save draft/i }));
    expect(await screen.findByText(/exceeds the open quantity/i)).toBeInTheDocument();
  });

  it("without a purchase order it needs a supplier and an item", async () => {
    open("/procurement/receipts/new");
    await userEvent.click(await screen.findByRole("button", { name: /save draft/i }));
    expect(await screen.findByText(/select a warehouse/i)).toBeInTheDocument();
    expect(screen.getByText(/select a supplier/i)).toBeInTheDocument();
    expect(screen.getByText(/select an item/i)).toBeInTheDocument();
    expect(createReceipt).not.toHaveBeenCalled();
  });
});
