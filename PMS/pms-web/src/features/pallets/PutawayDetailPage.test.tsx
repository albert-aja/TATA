import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const putawayTask = vi.fn();
const completePutaway = vi.fn();
const cancelPutaway = vi.fn();
vi.mock("./api", () => ({ palletsApi: { putawayTask: (id: string) => putawayTask(id), completePutaway: (id: string, k: string) => completePutaway(id, k), cancelPutaway: (id: string) => cancelPutaway(id) } }));
vi.mock("../org/api", () => ({
  orgApi: {
    warehouses: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]),
    bins: vi.fn().mockResolvedValue([{ id: "b1", warehouseId: "wa", code: "R1-A", active: true }, { id: "b2", warehouseId: "wa", code: "R1-B", active: true }]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import PutawayDetailPage from "./PutawayDetailPage";

const task = (over: object = {}) => ({
  id: "t1", no: "PUT/F1/12/2026/0001", factoryId: "fa", warehouseId: "wa", palletId: "p1", palletCode: "006141410000000011", fromBinId: "b1", toBinId: "b2", status: "OPEN",
  createdBy: "u", doneBy: null, doneAt: null, version: 0, ...over,
});
function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "me", fullName: "A", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<PutawayDetailPage />, { path: "/warehouse/putaway/:id", url: "/warehouse/putaway/t1" });

describe("PutawayDetailPage", () => {
  beforeEach(() => {
    putawayTask.mockReset().mockResolvedValue(task());
    completePutaway.mockReset().mockResolvedValue(task({ status: "DONE" }));
    cancelPutaway.mockReset().mockResolvedValue(task({ status: "CANCELLED" }));
    as(["INV_VIEW"]);
  });

  it("shows the task, the pallet link and both bins", async () => {
    open();
    expect(await screen.findByText("PUT/F1/12/2026/0001")).toBeInTheDocument();
    expect(await screen.findByText(/R1-A/)).toBeInTheDocument();
    expect(screen.getByText(/R1-B/)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "006141410000000011" })).toHaveAttribute("href", "/warehouse/pallets/p1");
    expect(screen.queryByRole("button", { name: /complete|cancel/i })).not.toBeInTheDocument();
  });

  it("completes with an idempotency key", async () => {
    as(["INV_VIEW", "INV_PUTAWAY"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /complete putaway/i }));
    await waitFor(() => expect(completePutaway).toHaveBeenCalledWith("t1", expect.stringMatching(/^[0-9a-f-]{36}$/)));
  });

  it("retries a failed completion with the same key", async () => {
    completePutaway.mockRejectedValueOnce({ response: { status: 500 } }).mockResolvedValue(task({ status: "DONE" }));
    as(["INV_VIEW", "INV_PUTAWAY"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /complete putaway/i }));
    await waitFor(() => expect(completePutaway).toHaveBeenCalledTimes(1));
    await userEvent.click(await screen.findByRole("button", { name: /complete putaway/i }));
    await waitFor(() => expect(completePutaway).toHaveBeenCalledTimes(2));
    expect(completePutaway.mock.calls[1][1]).toBe(completePutaway.mock.calls[0][1]);
  });

  it("shows the server's message when completing is refused and stays on the page", async () => {
    completePutaway.mockRejectedValue({ response: { status: 422, data: { message: "Line 1: Insufficient stock for STEEL in this location" } } });
    as(["INV_VIEW", "INV_PUTAWAY"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /complete putaway/i }));
    expect(await screen.findByText(/insufficient stock for STEEL/i)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /complete putaway/i })).toBeInTheDocument();
  });

  it("cancels an open task", async () => {
    as(["INV_VIEW", "INV_PUTAWAY"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /cancel task/i }));
    await waitFor(() => expect(cancelPutaway).toHaveBeenCalledWith("t1"));
  });

  it("is read-only once done", async () => {
    putawayTask.mockResolvedValue(task({ status: "DONE", doneAt: "2026-12-12T09:00:00Z" }));
    as(["INV_VIEW", "INV_PUTAWAY"]);
    open();
    expect(await screen.findByText(/done/i)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /complete putaway|cancel task/i })).not.toBeInTheDocument();
  });

  it("explains a 404", async () => {
    putawayTask.mockRejectedValue({ response: { status: 404 } });
    open();
    expect(await screen.findByText(/not found or you have no access/i)).toBeInTheDocument();
  });
});
