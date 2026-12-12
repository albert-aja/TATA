import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const pallet = vi.fn();
const createPutaway = vi.fn();
vi.mock("./api", () => ({ palletsApi: { pallet: (id: string) => pallet(id), createPutaway: (i: unknown, k?: string) => createPutaway(i, k) } }));
vi.mock("../org/api", () => ({
  orgApi: {
    warehouses: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]),
    bins: vi.fn().mockResolvedValue([{ id: "b1", warehouseId: "wa", code: "R1-A", active: true }, { id: "b2", warehouseId: "wa", code: "R1-B", active: true }]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import PutawayCreatePage from "./PutawayCreatePage";

const pal = { id: "p1", code: "006141410000000011", factoryId: "fa", warehouseId: "wa", binId: "b1", status: "OPEN", labelPrintedAt: null, createdBy: "u", version: 0, consistent: true,
  contents: [{ itemId: "i1", itemCode: "STEEL", itemName: "Steel", lotId: null, lotNo: null, inventoryClass: "RAW", qty: 6, uom: "KG", serials: [] }] };
const open = () => renderWithProviders(<PutawayCreatePage />, { path: "/warehouse/putaway/new", url: "/warehouse/putaway/new?palletId=p1" });

describe("PutawayCreatePage", () => {
  beforeEach(() => {
    pallet.mockReset().mockResolvedValue(pal);
    createPutaway.mockReset().mockResolvedValue({ id: "t9" });
  });

  it("shows the pallet and offers every bin of its warehouse except the current one", async () => {
    open();
    expect(await screen.findByText(/006141410000000011/)).toBeInTheDocument();
    expect(screen.getByText(/STEEL/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("combobox", { name: /target bin/i }));
    expect(await screen.findByRole("option", { name: "R1-B" })).toBeInTheDocument();
    expect(screen.queryByRole("option", { name: "R1-A" })).not.toBeInTheDocument();
  });

  it("requires a bin, then creates the task with a key and opens it", async () => {
    open();
    await userEvent.click(await screen.findByRole("button", { name: /create task/i }));
    expect(await screen.findByText(/select a target bin/i)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("combobox", { name: /target bin/i }));
    await userEvent.click(await screen.findByRole("option", { name: "R1-B" }));
    await userEvent.click(screen.getByRole("button", { name: /create task/i }));
    await waitFor(() => expect(createPutaway).toHaveBeenCalledWith({ palletId: "p1", toBinId: "b2" }, expect.stringMatching(/^[0-9a-f-]{36}$/)));
    expect(await screen.findByText("elsewhere")).toBeInTheDocument();
  });

  it("shows the server's message when the task is refused", async () => {
    createPutaway.mockRejectedValue({ response: { status: 409, data: { message: "The pallet already has an open putaway task" } } });
    open();
    await userEvent.click(await screen.findByRole("combobox", { name: /target bin/i }));
    await userEvent.click(await screen.findByRole("option", { name: "R1-B" }));
    await userEvent.click(screen.getByRole("button", { name: /create task/i }));
    expect(await screen.findByText(/already has an open putaway task/i)).toBeInTheDocument();
  });
});
