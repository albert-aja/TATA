import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const pallet = vi.fn();
const replaceContents = vi.fn();
const closePallet = vi.fn();
const reopenPallet = vi.fn();
const printLabel = vi.fn();
vi.mock("./api", () => ({
  palletsApi: {
    pallet: (id: string) => pallet(id), replaceContents: (id: string, l: unknown) => replaceContents(id, l), closePallet: (id: string) => closePallet(id),
    reopenPallet: (id: string) => reopenPallet(id), printLabel: (id: string, c: number, k?: string) => printLabel(id, c, k),
  },
}));
vi.mock("../org/api", () => ({
  orgApi: {
    warehouses: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]),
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
      ]),
      uoms: vi.fn().mockResolvedValue([]),
    },
  };
});

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import PalletDetailPage from "./PalletDetailPage";

const pal = (over: object = {}) => ({
  id: "p1", code: "006141410000000011", factoryId: "fa", warehouseId: "wa", binId: "b1", status: "OPEN", labelPrintedAt: null, createdBy: "u", version: 0, consistent: true,
  contents: [{ itemId: "i1", itemCode: "STEEL", itemName: "Steel", lotId: "l1", lotNo: "LOT-1", inventoryClass: "RAW", qty: 6, uom: "KG", serials: [] }],
  ...over,
});
function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "me", fullName: "A", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<PalletDetailPage />, { path: "/warehouse/pallets/:id", url: "/warehouse/pallets/p1" });

describe("PalletDetailPage", () => {
  beforeEach(() => {
    pallet.mockReset().mockResolvedValue(pal());
    [replaceContents, closePallet, reopenPallet].forEach((m) => m.mockReset().mockResolvedValue(pal()));
    printLabel.mockReset().mockResolvedValue({ code: "006141410000000011", barcodeText: "(00)006141410000000011", human: "(00) 006141410000000011", copies: 2, format: "SSCC", printedAt: "2026-12-12T09:00:00Z", duplicate: false,
      lines: [{ itemCode: "STEEL", itemName: "Steel", lotNo: "LOT-1", qty: 6, uom: "KG" }] });
    as(["INV_VIEW"]);
  });

  it("shows the code, location and contents with lot, serials and quantity", async () => {
    pallet.mockResolvedValue(pal({ contents: [
      { itemId: "i1", itemCode: "STEEL", itemName: "Steel", lotId: "l1", lotNo: "LOT-1", inventoryClass: "RAW", qty: 6, uom: "KG", serials: [] },
      { itemId: "i2", itemCode: "MOTOR", itemName: "Motor", lotId: null, lotNo: null, inventoryClass: "RAW", qty: 2, uom: "PCS", serials: ["SN-1", "SN-2"] },
    ] }));
    open();
    expect(await screen.findByText("006141410000000011")).toBeInTheDocument();
    expect(await screen.findByText(/RM/)).toBeInTheDocument();
    expect((screen.getByText("STEEL").closest("tr") as HTMLElement)).toHaveTextContent("LOT-1");
    expect((screen.getByText("MOTOR").closest("tr") as HTMLElement)).toHaveTextContent("SN-1, SN-2");
    expect(screen.queryByRole("button", { name: /edit contents|close pallet|print label/i })).not.toBeInTheDocument();
  });

  it("warns when the contents no longer match the stock at the location", async () => {
    pallet.mockResolvedValue(pal({ consistent: false }));
    open();
    expect(await screen.findByText(/no longer matches the stock/i)).toBeInTheDocument();
  });

  it("closes and reopens with INV_PALLET", async () => {
    as(["INV_VIEW", "INV_PALLET"]);
    const { unmount } = open();
    await userEvent.click(await screen.findByRole("button", { name: /close pallet/i }));
    await waitFor(() => expect(closePallet).toHaveBeenCalledWith("p1"));
    unmount();
    pallet.mockResolvedValue(pal({ status: "CLOSED" }));
    open();
    await userEvent.click(await screen.findByRole("button", { name: /reopen pallet/i }));
    await waitFor(() => expect(reopenPallet).toHaveBeenCalledWith("p1"));
    expect(screen.queryByRole("button", { name: /edit contents/i })).not.toBeInTheDocument();
  });

  it("edits contents with lot and serial rules and saves the replacement set", async () => {
    as(["INV_VIEW", "INV_PALLET"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /edit contents/i }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.click(within(dialog).getByRole("button", { name: /add line/i }));
    const line2 = within(dialog).getByRole("group", { name: /line 2/i });
    await userEvent.click(within(line2).getByRole("combobox", { name: /item/i }));
    await userEvent.click(await screen.findByRole("option", { name: /MOTOR/ }));
    await userEvent.type(within(line2).getByLabelText(/quantity/i), "2");
    await userEvent.type(within(line2).getByLabelText(/serial numbers/i), "SN-1");
    await userEvent.click(within(dialog).getByRole("button", { name: /^save$/i }));
    expect(await within(dialog).findByText(/enter 2 serial numbers/i)).toBeInTheDocument();
    expect(replaceContents).not.toHaveBeenCalled();
    await userEvent.type(within(line2).getByLabelText(/serial numbers/i), "{enter}SN-2");
    await userEvent.click(within(dialog).getByRole("button", { name: /^save$/i }));
    await waitFor(() => expect(replaceContents).toHaveBeenCalledWith("p1", [
      expect.objectContaining({ itemId: "i1", qty: 6, lotNo: "LOT-1" }),
      expect.objectContaining({ itemId: "i2", qty: 2, serials: ["SN-1", "SN-2"] }),
    ]));
  });

  it("shows the server's message when the contents are refused", async () => {
    replaceContents.mockRejectedValue({ response: { status: 422, data: { message: "Line 1: STEEL: only 4 KG is available at this location" } } });
    as(["INV_VIEW", "INV_PALLET"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /edit contents/i }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.click(within(dialog).getByRole("button", { name: /^save$/i }));
    expect(await within(dialog).findByText(/only 4 KG is available/i)).toBeInTheDocument();
  });

  it("prints a label with a key, shows the barcode text and keeps the key for a retry", async () => {
    printLabel.mockRejectedValueOnce({ response: { status: 500 } });
    as(["INV_VIEW", "INV_PALLET"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /print label/i }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.clear(within(dialog).getByLabelText(/copies/i));
    await userEvent.type(within(dialog).getByLabelText(/copies/i), "2");
    await userEvent.click(within(dialog).getByRole("button", { name: /^print$/i }));
    await waitFor(() => expect(printLabel).toHaveBeenCalledTimes(1));
    await userEvent.click(within(dialog).getByRole("button", { name: /^print$/i }));
    expect(await within(dialog).findByText("(00)006141410000000011")).toBeInTheDocument();
    expect(printLabel.mock.calls[0][1]).toBe(2);
    expect(printLabel.mock.calls[1][2]).toBe(printLabel.mock.calls[0][2]);
  });

  it("offers Put away to people who can, only when the pallet holds stock", async () => {
    as(["INV_VIEW", "INV_PUTAWAY"]);
    open();
    expect(await screen.findByRole("link", { name: /put away/i })).toHaveAttribute("href", "/warehouse/putaway/new?palletId=p1");
  });

  it("explains a 404", async () => {
    pallet.mockRejectedValue({ response: { status: 404 } });
    open();
    expect(await screen.findByText(/not found or you have no access/i)).toBeInTheDocument();
  });
});
