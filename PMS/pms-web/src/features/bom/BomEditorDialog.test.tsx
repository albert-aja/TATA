import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const create = vi.fn();
vi.mock("./api", () => ({ bomApi: { create: (i: string, c: unknown) => create(i, c), update: vi.fn() } }));
const item = vi.hoisted(() => (id: string, code: string, kind: string) => ({ id, code, name: code + " name", kind, baseUom: "PCS", status: "ACTIVE" }));
vi.mock("../items/api", () => ({
  itemsApi: {
    list: vi.fn().mockResolvedValue([item("fg", "TABLE", "FINISHED_GOOD"), item("rm", "SCREW", "RAW_MATERIAL")]),
    uoms: vi.fn().mockResolvedValue([{ code: "PCS", name: "Piece", dimension: "COUNT" }]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import BomEditorDialog from "./BomEditorDialog";

describe("BomEditorDialog (create)", () => {
  beforeEach(() => create.mockReset().mockResolvedValue({ bomId: "b9", versionNo: 1 }));

  it("blocks saving an empty form and does not call the API", async () => {
    renderWithProviders(<BomEditorDialog open onClose={vi.fn()} />);
    await userEvent.click(await screen.findByRole("button", { name: /create bom/i }));
    expect(await screen.findByText(/choose the finished or semi-finished item/i)).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
  });

  it("creates a BOM from a product and one component", async () => {
    const onCreated = vi.fn();
    renderWithProviders(<BomEditorDialog open onClose={vi.fn()} onCreated={onCreated} />);
    await userEvent.click(await screen.findByLabelText("Product"));
    await userEvent.click(await screen.findByRole("option", { name: /TABLE – TABLE name/ }));
    await userEvent.click(screen.getByLabelText("Component"));
    await userEvent.click(await screen.findByRole("option", { name: /SCREW – SCREW name/ }));
    await userEvent.type(screen.getByLabelText("Qty"), "4");
    await userEvent.click(screen.getByRole("button", { name: /create bom/i }));
    await waitFor(() => expect(create).toHaveBeenCalled());
    const [itemId, content] = create.mock.calls[0] as [string, { baseUom: string; lines: { componentItemId: string; qtyPerBase: number; uom: string }[] }];
    expect(itemId).toBe("fg");
    expect(content.baseUom).toBe("PCS");
    expect(content.lines).toEqual([expect.objectContaining({ componentItemId: "rm", qtyPerBase: 4, uom: "PCS" })]);
    await waitFor(() => expect(onCreated).toHaveBeenCalledWith("b9"));
  });

  it("offers only finished and semi-finished items as the product", async () => {
    renderWithProviders(<BomEditorDialog open onClose={vi.fn()} />);
    await userEvent.click(await screen.findByLabelText("Product"));
    const list = await screen.findByRole("listbox");
    expect(within(list).getByText(/TABLE/)).toBeInTheDocument();
    expect(within(list).queryByText(/SCREW/)).not.toBeInTheDocument();
  });
});
