import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const create = vi.fn();
vi.mock("./api", () => ({ woApi: { create: (i: unknown) => create(i), update: vi.fn() } }));
const item = vi.hoisted(() => (id: string, code: string, kind: string) => ({ id, code, name: code + " name", kind, baseUom: "PCS", status: "ACTIVE" }));
vi.mock("../org/api", () => ({
  orgApi: { factories: vi.fn().mockResolvedValue([{ id: "fa", code: "FA", name: "Factory A", legalEntityId: "le", timezone: "UTC", active: true }]), warehousesOfFactory: vi.fn().mockResolvedValue([]) },
}));
vi.mock("../items/api", () => ({
  itemsApi: {
    list: vi.fn().mockResolvedValue([item("fg", "TABLE", "FINISHED_GOOD"), item("rm", "SCREW", "RAW_MATERIAL")]),
    uoms: vi.fn().mockResolvedValue([{ code: "PCS", name: "Piece", dimension: "COUNT" }]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import WorkOrderFormDialog from "./WorkOrderFormDialog";

describe("WorkOrderFormDialog (create)", () => {
  beforeEach(() => create.mockReset().mockResolvedValue({ id: "w9" }));

  it("blocks saving an empty form", async () => {
    renderWithProviders(<WorkOrderFormDialog open onClose={vi.fn()} />);
    await userEvent.click(await screen.findByRole("button", { name: /create work order/i }));
    expect(await screen.findByText(/choose a factory/i)).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
  });

  it("offers only finished and semi-finished products, then creates the order", async () => {
    const onCreated = vi.fn();
    renderWithProviders(<WorkOrderFormDialog open onClose={vi.fn()} onCreated={onCreated} />);
    await userEvent.click(await screen.findByLabelText("Factory"));
    await userEvent.click(await screen.findByRole("option", { name: /FA – Factory A/ }));
    await userEvent.click(screen.getByLabelText("Product"));
    expect(screen.queryByRole("option", { name: /SCREW/ })).not.toBeInTheDocument();
    await userEvent.click(await screen.findByRole("option", { name: /TABLE – TABLE name/ }));
    await userEvent.type(screen.getByLabelText("Planned quantity"), "25");
    await userEvent.click(screen.getByRole("button", { name: /create work order/i }));
    await waitFor(() => expect(create).toHaveBeenCalled());
    expect(create.mock.calls[0][0]).toEqual(expect.objectContaining({ factoryId: "fa", itemId: "fg", plannedQty: 25, uom: "PCS", priority: 5 }));
    await waitFor(() => expect(onCreated).toHaveBeenCalledWith("w9"));
  });

  it("flags an end date before the start date", async () => {
    renderWithProviders(<WorkOrderFormDialog open onClose={vi.fn()} />);
    await userEvent.type(await screen.findByLabelText("Planned start"), "2026-12-20");
    await userEvent.type(screen.getByLabelText("Planned end"), "2026-12-10");
    expect(await screen.findByText(/end cannot be before start/i)).toBeInTheDocument();
  });
});
