import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const create = vi.fn();
const update = vi.fn();
vi.mock("./api", () => ({
  itemsApi: {
    uoms: vi.fn().mockResolvedValue([{ code: "KG", name: "Kilogram", dimension: "MASS" }, { code: "PCS", name: "Piece", dimension: "COUNT" }]),
    categories: vi.fn().mockResolvedValue([{ id: "c1", code: "METAL", name: "Metals", parentId: null, active: true, version: 0 }]),
    create: (v: unknown) => create(v),
    update: (id: string, v: unknown) => update(id, v),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import ItemFormDialog from "./ItemFormDialog";
import type { Item } from "./types";

async function pick(label: RegExp, option: string | RegExp) {
  await userEvent.click(screen.getByRole("combobox", { name: label }));
  await userEvent.click(await screen.findByRole("option", { name: option }));
}

const existing: Item = {
  id: "i1", code: "STEEL-1", name: "Steel sheet", kind: "RAW_MATERIAL", categoryId: null, baseUom: "KG", isLotTracked: true,
  isSerialTracked: false, shelfLifeDays: 30, gtin: null, isPurchased: true, isManufactured: false, isSoldExternally: false,
  costGranularity: "LOT", status: "ACTIVE", version: 4,
};

describe("ItemFormDialog", () => {
  beforeEach(() => {
    create.mockReset().mockResolvedValue({ id: "i9" });
    update.mockReset().mockResolvedValue({ id: "i1" });
  });

  it("requires code, name, kind and base unit", async () => {
    renderWithProviders(<ItemFormDialog open onClose={() => {}} />);
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    expect(await screen.findByText(/code is required/i)).toBeInTheDocument();
    expect(screen.getByText(/name is required/i)).toBeInTheDocument();
    expect(screen.getByText(/select a kind/i)).toBeInTheDocument();
    expect(screen.getByText(/select a base unit/i)).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
  });

  it("rejects codes with illegal characters", async () => {
    renderWithProviders(<ItemFormDialog open onClose={() => {}} />);
    await userEvent.type(screen.getByLabelText(/^code/i), "bad code!");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    expect(await screen.findByText(/letters, digits/i)).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
  });

  it("keeps shelf life disabled until Lot tracked is ticked and clears it when unticked", async () => {
    renderWithProviders(<ItemFormDialog open onClose={() => {}} />);
    const shelf = screen.getByLabelText(/shelf life/i);
    expect(shelf).toBeDisabled();
    await userEvent.click(screen.getByLabelText(/lot tracked/i));
    expect(shelf).toBeEnabled();
    await userEvent.type(shelf, "30");
    expect(shelf).toHaveValue(30);
    await userEvent.click(screen.getByLabelText(/lot tracked/i));
    expect(shelf).toBeDisabled();
    await userEvent.click(screen.getByLabelText(/lot tracked/i));
    expect(screen.getByLabelText(/shelf life/i)).toHaveValue(null);
  });

  it("rejects an invalid GTIN", async () => {
    renderWithProviders(<ItemFormDialog open onClose={() => {}} />);
    await userEvent.type(screen.getByLabelText(/^code/i), "TV-1");
    await userEvent.type(screen.getByLabelText(/^name/i), "Television");
    await pick(/^kind/i, /finished good/i);
    await pick(/base unit/i, /PCS/);
    await userEvent.type(screen.getByLabelText(/gtin/i), "4006381333930");
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    expect(await screen.findByText(/invalid gtin/i)).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
  });

  it("submits the exact payload with the code upper-cased", async () => {
    const onClose = vi.fn();
    renderWithProviders(<ItemFormDialog open onClose={onClose} />);
    await userEvent.type(screen.getByLabelText(/^code/i), "rm-1");
    await userEvent.type(screen.getByLabelText(/^name/i), "Steel");
    await pick(/^kind/i, /raw material/i);
    await pick(/base unit/i, /KG/);
    await pick(/category/i, /METAL/);
    await userEvent.click(screen.getByLabelText(/lot tracked/i));
    await userEvent.type(screen.getByLabelText(/shelf life/i), "30");
    await userEvent.click(screen.getByLabelText(/purchased/i));
    await userEvent.click(screen.getByRole("button", { name: /^create/i }));
    await waitFor(() => expect(create).toHaveBeenCalledWith({
      code: "RM-1", name: "Steel", kind: "RAW_MATERIAL", baseUom: "KG", categoryId: "c1", isLotTracked: true, isSerialTracked: false,
      shelfLifeDays: 30, gtin: null, isPurchased: true, isManufactured: false, isSoldExternally: false, costGranularity: "LOT",
    }));
    await waitFor(() => expect(onClose).toHaveBeenCalled());
  });

  it("edit mode shows code, kind and base unit read-only and sends the version without them", async () => {
    renderWithProviders(<ItemFormDialog open onClose={() => {}} item={existing} />);
    expect(screen.getByLabelText(/^code/i)).toBeDisabled();
    expect(screen.getByLabelText(/^code/i)).toHaveValue("STEEL-1");
    expect(screen.getByRole("combobox", { name: /^kind/i })).toHaveAttribute("aria-disabled", "true");
    await userEvent.clear(screen.getByLabelText(/^name/i));
    await userEvent.type(screen.getByLabelText(/^name/i), "Steel plate");
    await userEvent.click(screen.getByRole("button", { name: /save/i }));
    await waitFor(() => expect(update).toHaveBeenCalledTimes(1));
    const [id, payload] = update.mock.calls[0];
    expect(id).toBe("i1");
    expect(payload).toMatchObject({ name: "Steel plate", version: 4, isLotTracked: true, shelfLifeDays: 30 });
    expect(payload).not.toHaveProperty("code");
    expect(payload).not.toHaveProperty("kind");
    expect(payload).not.toHaveProperty("baseUom");
  });

  it("explains a version conflict instead of closing silently", async () => {
    update.mockRejectedValue({ response: { status: 409 } });
    const onClose = vi.fn();
    renderWithProviders(<ItemFormDialog open onClose={onClose} item={existing} />);
    await userEvent.click(screen.getByRole("button", { name: /save/i }));
    expect(await screen.findByText(/changed by someone else/i)).toBeInTheDocument();
    expect(onClose).not.toHaveBeenCalled();
  });
});
