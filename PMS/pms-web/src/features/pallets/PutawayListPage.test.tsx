import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const putawayTasks = vi.fn();
vi.mock("./api", () => ({ palletsApi: { putawayTasks: (p: unknown) => putawayTasks(p) } }));
vi.mock("../org/api", () => ({ orgApi: { warehouses: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import PutawayListPage from "./PutawayListPage";

const rows = [
  { id: "t1", no: "PUT/F1/12/2026/0001", warehouseId: "wa", palletId: "p1", palletCode: "006141410000000011", fromBinId: "b1", toBinId: "b2", status: "OPEN", createdAt: "2026-12-12T08:00:00Z" },
  { id: "t2", no: "PUT/F1/12/2026/0002", warehouseId: "wa", palletId: "p2", palletCode: "006141410000000028", fromBinId: null, toBinId: "b2", status: "DONE", createdAt: "2026-12-11T08:00:00Z" },
];

describe("PutawayListPage", () => {
  beforeEach(() => {
    putawayTasks.mockReset().mockResolvedValue(rows);
    useAuthStore.setState({ profile: { id: "me", fullName: "A", permissions: ["INV_VIEW"], orgWidePermissions: [], grants: [] }, loaded: true });
  });

  it("lists tasks with pallet code, warehouse and status and links to the detail", async () => {
    renderWithProviders(<PutawayListPage />);
    const link = await screen.findByRole("link", { name: "PUT/F1/12/2026/0001" });
    expect(link).toHaveAttribute("href", "/warehouse/putaway/t1");
    const row = link.closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("006141410000000011");
    expect(row).toHaveTextContent("RM");
    expect(row).toHaveTextContent(/open/i);
  });

  it("filters by status", async () => {
    renderWithProviders(<PutawayListPage />);
    await screen.findByText("PUT/F1/12/2026/0001");
    await userEvent.click(screen.getByRole("combobox", { name: /status/i }));
    await userEvent.click(await screen.findByRole("option", { name: /^done$/i }));
    await waitFor(() => expect(putawayTasks).toHaveBeenLastCalledWith(expect.objectContaining({ status: "DONE" })));
  });

  it("shows an empty state", async () => {
    putawayTasks.mockResolvedValue([]);
    renderWithProviders(<PutawayListPage />);
    expect(await screen.findByText(/no putaway tasks/i)).toBeInTheDocument();
  });
});
