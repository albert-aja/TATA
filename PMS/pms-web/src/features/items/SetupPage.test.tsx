import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const createUom = vi.fn();
const createConversion = vi.fn();
const createCategory = vi.fn();
const updateCategory = vi.fn();
vi.mock("./api", () => ({
  itemsApi: {
    uoms: vi.fn().mockResolvedValue([
      { code: "KG", name: "Kilogram", dimension: "MASS" }, { code: "G", name: "Gram", dimension: "MASS" }, { code: "PCS", name: "Piece", dimension: "COUNT" },
    ]),
    conversions: vi.fn().mockResolvedValue([{ id: "cv1", itemId: null, fromUom: "KG", toUom: "G", factor: 1000 }]),
    categories: vi.fn().mockResolvedValue([
      { id: "c1", code: "METAL", name: "Metals", parentId: null, active: true, version: 3 },
      { id: "c2", code: "STEEL", name: "Steel", parentId: "c1", active: true, version: 0 },
    ]),
    list: vi.fn().mockResolvedValue([{ id: "i1", code: "STEEL-1", name: "Steel sheet" }]),
    createUom: (v: unknown) => createUom(v),
    createConversion: (v: unknown) => createConversion(v),
    createCategory: (v: unknown) => createCategory(v),
    updateCategory: (id: string, v: unknown) => updateCategory(id, v),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import SetupPage from "./SetupPage";

function as(permissions: string[], orgWide: string[]) {
  useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions, orgWidePermissions: orgWide, grants: [] }, loaded: true });
}
async function pick(label: RegExp, option: string | RegExp) {
  await userEvent.click(screen.getByRole("combobox", { name: label }));
  await userEvent.click(await screen.findByRole("option", { name: option }));
}

describe("SetupPage", () => {
  beforeEach(() => {
    [createUom, createConversion, createCategory, updateCategory].forEach((m) => m.mockReset().mockResolvedValue({}));
    as(["ITEM_VIEW", "ITEM_MANAGE"], ["ITEM_MANAGE"]);
  });

  it("shows units, conversions and the category tree on their tabs", async () => {
    renderWithProviders(<SetupPage />);
    expect(await screen.findByText("Kilogram")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("tab", { name: /conversions/i }));
    const conv = (await screen.findByText("1000")).closest("tr") as HTMLElement;
    expect(conv).toHaveTextContent("KG");
    expect(conv).toHaveTextContent("G");
    await userEvent.click(screen.getByRole("tab", { name: /categories/i }));
    const child = (await screen.findByText("Steel")).closest("tr") as HTMLElement;
    const root = screen.getByText("Metals").closest("tr") as HTMLElement;
    expect(root).toHaveAttribute("data-depth", "0");
    expect(child).toHaveAttribute("data-depth", "1");
  });

  it("hides every management button without organization-wide ITEM_MANAGE", async () => {
    as(["ITEM_VIEW", "ITEM_MANAGE"], []);
    renderWithProviders(<SetupPage />);
    await screen.findByText("Kilogram");
    expect(screen.queryByRole("button", { name: /new unit/i })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("tab", { name: /conversions/i }));
    expect(screen.queryByRole("button", { name: /new conversion/i })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("tab", { name: /categories/i }));
    expect(screen.queryByRole("button", { name: /new category/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("switch", { name: /active metal/i })).not.toBeInTheDocument();
  });

  it("creates a unit with an upper-cased code", async () => {
    renderWithProviders(<SetupPage />);
    await userEvent.click(await screen.findByRole("button", { name: /new unit/i }));
    await userEvent.type(screen.getByLabelText(/^code/i), "bx2");
    await userEvent.type(screen.getByLabelText(/^name/i), "Box of two");
    await pick(/dimension/i, "COUNT");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    await waitFor(() => expect(createUom).toHaveBeenCalledWith({ code: "BX2", name: "Box of two", dimension: "COUNT" }));
  });

  it("blocks a conversion factor of zero or less and creates a valid one", async () => {
    renderWithProviders(<SetupPage />);
    await userEvent.click(await screen.findByRole("tab", { name: /conversions/i }));
    await userEvent.click(await screen.findByRole("button", { name: /new conversion/i }));
    await pick(/from unit/i, /^G /);
    await pick(/to unit/i, /KG/);
    await userEvent.type(screen.getByLabelText(/factor/i), "0");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    expect(await screen.findByText(/above 0/i)).toBeInTheDocument();
    expect(createConversion).not.toHaveBeenCalled();
    await userEvent.clear(screen.getByLabelText(/factor/i));
    await userEvent.type(screen.getByLabelText(/factor/i), "0.001");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    await waitFor(() => expect(createConversion).toHaveBeenCalledWith({ fromUom: "G", toUom: "KG", factor: 0.001 }));
  });

  it("rejects factors with more than 6 decimals or 12 integer digits before calling the API", async () => {
    renderWithProviders(<SetupPage />);
    await userEvent.click(await screen.findByRole("tab", { name: /conversions/i }));
    await userEvent.click(await screen.findByRole("button", { name: /new conversion/i }));
    await pick(/from unit/i, /^KG /);
    await pick(/to unit/i, /PCS/);
    await userEvent.type(screen.getByLabelText(/factor/i), "0.0000001");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    expect(await screen.findByText(/6 decimals/i)).toBeInTheDocument();
    expect(createConversion).not.toHaveBeenCalled();
  });

  it("sends the item id for an item-specific conversion and shows the server's rejection text", async () => {
    createConversion.mockRejectedValue({ response: { data: { message: "A global conversion must stay within one dimension" } } });
    renderWithProviders(<SetupPage />);
    await userEvent.click(await screen.findByRole("tab", { name: /conversions/i }));
    await userEvent.click(await screen.findByRole("button", { name: /new conversion/i }));
    await pick(/from unit/i, /^KG /);
    await pick(/to unit/i, /PCS/);
    await pick(/item \(optional\)/i, /STEEL-1/);
    await userEvent.type(screen.getByLabelText(/factor/i), "2");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    await waitFor(() => expect(createConversion).toHaveBeenCalledWith({ itemId: "i1", fromUom: "KG", toUom: "PCS", factor: 2 }));
    expect(await screen.findByText(/within one dimension/i)).toBeInTheDocument();
  });

  it("creates a category under a parent and toggles a category inactive", async () => {
    renderWithProviders(<SetupPage />);
    await userEvent.click(await screen.findByRole("tab", { name: /categories/i }));
    await userEvent.click(await screen.findByRole("button", { name: /new category/i }));
    await userEvent.type(screen.getByLabelText(/^code/i), "alloy");
    await userEvent.type(screen.getByLabelText(/^name/i), "Alloys");
    await pick(/parent/i, /METAL/);
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    await waitFor(() => expect(createCategory).toHaveBeenCalledWith({ code: "ALLOY", name: "Alloys", parentId: "c1" }));

    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    const row = screen.getByText("Steel").closest("tr") as HTMLElement;
    await userEvent.click(within(row).getByRole("switch", { name: /active steel/i }));
    await waitFor(() => expect(updateCategory).toHaveBeenCalledWith("c2", { name: "Steel", parentId: "c1", active: false, version: 0 }));
  });
});
