import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const list = vi.fn();
vi.mock("./api", () => ({ itemsApi: { list: (p: unknown) => list(p) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import ItemListPage from "./ItemListPage";

const base = { categoryId: null, baseUom: "KG", isPurchased: true, isManufactured: false, isSoldExternally: false, version: 0, attributes: {} };
const rows = [
  { ...base, id: "i1", code: "STEEL-1", name: "Steel sheet", kind: "RAW_MATERIAL", isLotTracked: true, isSerialTracked: false, status: "ACTIVE" },
  { ...base, id: "i2", code: "TV-55", name: "Television 55", kind: "FINISHED_GOOD", baseUom: "PCS", isLotTracked: false, isSerialTracked: true, status: "INACTIVE" },
];

function as(permissions: string[], orgWide: string[]) {
  useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions, orgWidePermissions: orgWide, grants: [] }, loaded: true });
}

describe("ItemListPage", () => {
  beforeEach(() => {
    list.mockReset().mockResolvedValue(rows);
    as(["ITEM_VIEW"], []);
  });

  it("lists items with tracking chips, status and a link to the detail page", async () => {
    renderWithProviders(<ItemListPage />);
    const link = await screen.findByRole("link", { name: /Steel sheet/ });
    expect(link).toHaveAttribute("href", "/items/i1");
    const steelRow = link.closest("tr") as HTMLElement;
    expect(steelRow).toHaveTextContent("Lot");
    expect(steelRow).not.toHaveTextContent("Serial");
    const tvRow = screen.getByText("Television 55").closest("tr") as HTMLElement;
    expect(tvRow).toHaveTextContent("Serial");
    expect(tvRow).toHaveTextContent(/inactive/i);
  });

  it("searches by text after a short pause", async () => {
    renderWithProviders(<ItemListPage />);
    await screen.findByText("Steel sheet");
    await userEvent.type(screen.getByLabelText(/search/i), "steel");
    await waitFor(() => expect(list).toHaveBeenLastCalledWith(expect.objectContaining({ q: "steel" })), { timeout: 3000 });
  });

  it("filters by kind", async () => {
    renderWithProviders(<ItemListPage />);
    await screen.findByText("Steel sheet");
    await userEvent.click(screen.getByRole("combobox", { name: /kind/i }));
    await userEvent.click(await screen.findByRole("option", { name: /finished good/i }));
    await waitFor(() => expect(list).toHaveBeenLastCalledWith(expect.objectContaining({ kind: "FINISHED_GOOD" })));
  });

  it("hides New item unless ITEM_MANAGE is held organization-wide", async () => {
    as(["ITEM_VIEW", "ITEM_MANAGE"], []);
    renderWithProviders(<ItemListPage />);
    await screen.findByText("Steel sheet");
    expect(screen.queryByRole("button", { name: /new item/i })).not.toBeInTheDocument();
  });

  it("shows New item with organization-wide ITEM_MANAGE", async () => {
    as(["ITEM_VIEW", "ITEM_MANAGE"], ["ITEM_MANAGE"]);
    renderWithProviders(<ItemListPage />);
    expect(await screen.findByRole("button", { name: /new item/i })).toBeInTheDocument();
  });

  it("shows an empty state", async () => {
    list.mockResolvedValue([]);
    renderWithProviders(<ItemListPage />);
    expect(await screen.findByText(/no items/i)).toBeInTheDocument();
  });
});
