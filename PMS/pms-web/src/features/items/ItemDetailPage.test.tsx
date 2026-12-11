import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const get = vi.fn();
const factoriesOf = vi.fn();
const setFactory = vi.fn();
const deactivate = vi.fn();
const activate = vi.fn();
const itemConversions = vi.fn();
vi.mock("./api", () => ({
  itemsApi: {
    get: (id: string) => get(id), factories: (id: string) => factoriesOf(id), setFactory: (f: string, i: string, v: unknown) => setFactory(f, i, v),
    deactivate: (id: string) => deactivate(id), activate: (id: string) => activate(id), conversions: (id: string) => itemConversions(id),
    uoms: vi.fn().mockResolvedValue([{ code: "KG", name: "Kilogram", dimension: "MASS" }]), categories: vi.fn().mockResolvedValue([]), update: vi.fn(),
  },
}));
const orgFactories = vi.fn();
const orgWarehouses = vi.fn();
const warehousesOfFactory = vi.fn();
vi.mock("../org/api", () => ({
  orgApi: { factories: () => orgFactories(), warehouses: () => orgWarehouses(), warehousesOfFactory: (id: string) => warehousesOfFactory(id) },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import ItemDetailPage from "./ItemDetailPage";

const item = {
  id: "i1", code: "STEEL-1", name: "Steel sheet", kind: "RAW_MATERIAL", categoryId: null, baseUom: "KG", isLotTracked: true, isSerialTracked: false,
  shelfLifeDays: 30, gtin: null, isPurchased: true, isManufactured: false, isSoldExternally: false, status: "ACTIVE", version: 2,
};

function as(permissions: string[], orgWide: string[]) {
  useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions, orgWidePermissions: orgWide, grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<ItemDetailPage />, { path: "/items/:id", url: "/items/i1" });

describe("ItemDetailPage", () => {
  beforeEach(() => {
    get.mockReset().mockResolvedValue(item);
    factoriesOf.mockReset().mockResolvedValue([{ itemId: "i1", factoryId: "fa", active: true, defaultWarehouseId: "wa", reorderPoint: 10, safetyStock: 5 }]);
    setFactory.mockReset().mockResolvedValue({});
    itemConversions.mockReset().mockResolvedValue([{ id: "cv9", itemId: "i1", fromUom: "CTN", toUom: "KG", factor: 12.5 }]);
    deactivate.mockReset().mockResolvedValue({ ...item, status: "INACTIVE" });
    activate.mockReset().mockResolvedValue(item);
    orgFactories.mockReset().mockResolvedValue([
      { id: "fa", code: "FA", name: "Plant A", legalEntityId: "le", timezone: "UTC", active: true },
      { id: "fb", code: "FB", name: "Plant B", legalEntityId: "le", timezone: "UTC", active: true },
    ]);
    orgWarehouses.mockReset().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]);
    warehousesOfFactory.mockReset().mockImplementation(async (id: string) =>
      id === "fa" ? [{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }] : [{ id: "wb", factoryId: "fb", code: "FG", name: "Finished store", type: "FG", active: true }]);
  });

  it("shows the master data and where the item is active", async () => {
    as(["ITEM_VIEW"], []);
    open();
    expect(await screen.findByText("Steel sheet")).toBeInTheDocument();
    expect(screen.getByText(/STEEL-1/)).toBeInTheDocument();
    const row = (await screen.findByText("Plant A")).closest("tr") as HTMLElement;
    expect(within(row).getByText("Raw store")).toBeInTheDocument();
    expect(row).toHaveTextContent("10");
  });

  it("shows the conversions that belong to this item", async () => {
    as(["ITEM_VIEW"], []);
    open();
    const row = (await screen.findByText("12.5")).closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("CTN");
    expect(row).toHaveTextContent("KG");
    expect(itemConversions).toHaveBeenCalledWith("i1");
  });

  it("prefills the dialog from the existing activation so saving does not blank it", async () => {
    as(["ITEM_VIEW", "ITEM_MANAGE"], []);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /set in factory/i }));
    await userEvent.click(screen.getByRole("combobox", { name: /^factory/i }));
    await userEvent.click(await screen.findByRole("option", { name: /FA/ }));
    await waitFor(() => expect(screen.getByLabelText(/reorder point/i)).toHaveValue("10"));
    expect(screen.getByLabelText(/safety stock/i)).toHaveValue("5");
    await waitFor(() => expect(screen.getByRole("combobox", { name: /default warehouse/i })).toHaveTextContent(/RM/));
    await userEvent.click(screen.getByRole("button", { name: /^save/i }));
    await waitFor(() => expect(setFactory).toHaveBeenCalledWith("fa", "i1", { active: true, defaultWarehouseId: "wa", reorderPoint: 10, safetyStock: 5 }));
  });

  it("starts blank for a factory where the item is not set yet", async () => {
    as(["ITEM_VIEW", "ITEM_MANAGE"], []);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /set in factory/i }));
    await userEvent.click(screen.getByRole("combobox", { name: /^factory/i }));
    await userEvent.click(await screen.findByRole("option", { name: /FB/ }));
    await waitFor(() => expect(warehousesOfFactory).toHaveBeenCalledWith("fb"));
    expect(screen.getByLabelText(/reorder point/i)).toHaveValue("");
  });

  it("explains a 404 as item not found", async () => {
    as(["ITEM_VIEW"], []);
    get.mockRejectedValue({ response: { status: 404 } });
    open();
    expect(await screen.findByText(/item not found/i)).toBeInTheDocument();
  });

  it("hides Edit and Deactivate unless ITEM_MANAGE is organization-wide", async () => {
    as(["ITEM_VIEW", "ITEM_MANAGE"], []);
    open();
    await screen.findByText("Steel sheet");
    expect(screen.queryByRole("button", { name: /^edit/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /deactivate/i })).not.toBeInTheDocument();
  });

  it("deactivates the item for an organization-wide manager", async () => {
    as(["ITEM_VIEW", "ITEM_MANAGE"], ["ITEM_MANAGE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /deactivate/i }));
    await waitFor(() => expect(deactivate).toHaveBeenCalledWith("i1"));
  });

  it("offers Set in factory only to users who can manage items somewhere", async () => {
    as(["ITEM_VIEW"], []);
    open();
    await screen.findByText("Steel sheet");
    expect(screen.queryByRole("button", { name: /set in factory/i })).not.toBeInTheDocument();
  });

  it("saves the activation settings for the chosen factory and reloads warehouses when the factory changes", async () => {
    as(["ITEM_VIEW", "ITEM_MANAGE"], []);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /set in factory/i }));
    await userEvent.click(screen.getByRole("combobox", { name: /^factory/i }));
    await userEvent.click(await screen.findByRole("option", { name: /FB/ }));
    await waitFor(() => expect(warehousesOfFactory).toHaveBeenCalledWith("fb"));
    await userEvent.click(screen.getByRole("combobox", { name: /default warehouse/i }));
    await userEvent.click(await screen.findByRole("option", { name: /FG/ }));
    await userEvent.type(screen.getByLabelText(/reorder point/i), "12");
    await userEvent.type(screen.getByLabelText(/safety stock/i), "3");
    await userEvent.click(screen.getByRole("button", { name: /^save/i }));
    await waitFor(() => expect(setFactory).toHaveBeenCalledWith("fb", "i1", { active: true, defaultWarehouseId: "wb", reorderPoint: 12, safetyStock: 3 }));
  });

  it("blocks negative thresholds in the activation form", async () => {
    as(["ITEM_VIEW", "ITEM_MANAGE"], []);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /set in factory/i }));
    await userEvent.click(screen.getByRole("combobox", { name: /^factory/i }));
    await userEvent.click(await screen.findByRole("option", { name: /FA/ }));
    await userEvent.type(screen.getByLabelText(/reorder point/i), "-1");
    await userEvent.click(screen.getByRole("button", { name: /^save/i }));
    expect(await screen.findByText(/0 or more/i)).toBeInTheDocument();
    expect(setFactory).not.toHaveBeenCalled();
  });
});
