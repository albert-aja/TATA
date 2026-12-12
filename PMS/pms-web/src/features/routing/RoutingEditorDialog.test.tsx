import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const create = vi.fn();
vi.mock("./api", () => ({ routingApi: { create: (i: string, c: unknown) => create(i, c), update: vi.fn() } }));
const item = vi.hoisted(() => (id: string, code: string, kind: string) => ({ id, code, name: code + " name", kind, baseUom: "PCS", status: "ACTIVE" }));
vi.mock("../items/api", () => ({
  itemsApi: { list: vi.fn().mockResolvedValue([item("fg", "TABLE", "FINISHED_GOOD"), item("rm", "SCREW", "RAW_MATERIAL")]), uoms: vi.fn().mockResolvedValue([]) },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import RoutingEditorDialog from "./RoutingEditorDialog";

describe("RoutingEditorDialog (create)", () => {
  beforeEach(() => create.mockReset().mockResolvedValue({ routingId: "r9", versionNo: 1 }));

  it("blocks saving an empty form", async () => {
    renderWithProviders(<RoutingEditorDialog open onClose={vi.fn()} />);
    await userEvent.click(await screen.findByRole("button", { name: /create routing/i }));
    expect(await screen.findByText(/choose the finished or semi-finished item/i)).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
  });

  it("creates a routing with one operation", async () => {
    const onCreated = vi.fn();
    renderWithProviders(<RoutingEditorDialog open onClose={vi.fn()} onCreated={onCreated} />);
    await userEvent.click(await screen.findByLabelText("Product"));
    await userEvent.click(await screen.findByRole("option", { name: /TABLE – TABLE name/ }));
    await userEvent.type(screen.getByLabelText("Operation"), "Cut panels");
    await userEvent.type(screen.getByLabelText("Workstation type"), "CUTTING");
    await userEvent.clear(screen.getByLabelText("Run min/unit"));
    await userEvent.type(screen.getByLabelText("Run min/unit"), "1.5");
    await userEvent.click(screen.getByRole("button", { name: /create routing/i }));
    await waitFor(() => expect(create).toHaveBeenCalled());
    const [itemId, content] = create.mock.calls[0] as [string, { operations: { seq: number; name: string; workstationType: string; runMinPerUnit: number }[] }];
    expect(itemId).toBe("fg");
    expect(content.operations).toEqual([expect.objectContaining({ seq: 10, name: "Cut panels", workstationType: "CUTTING", runMinPerUnit: 1.5 })]);
    await waitFor(() => expect(onCreated).toHaveBeenCalledWith("r9"));
  });

  it("rejects duplicate sequence numbers on the client", async () => {
    renderWithProviders(<RoutingEditorDialog open onClose={vi.fn()} />);
    await userEvent.click(await screen.findByLabelText("Product"));
    await userEvent.click(await screen.findByRole("option", { name: /TABLE – TABLE name/ }));
    await userEvent.click(screen.getByRole("button", { name: /add operation/i }));
    await userEvent.type(screen.getAllByLabelText("Operation")[0], "A");
    await userEvent.type(screen.getAllByLabelText("Operation")[1], "B");
    await userEvent.type(screen.getAllByLabelText("Workstation type")[0], "X");
    await userEvent.type(screen.getAllByLabelText("Workstation type")[1], "X");
    await userEvent.clear(screen.getAllByLabelText("Seq")[1]);
    await userEvent.type(screen.getAllByLabelText("Seq")[1], "10");
    await userEvent.click(screen.getByRole("button", { name: /create routing/i }));
    expect((await screen.findAllByText(/seq \(unique\)/i)).length).toBeGreaterThan(0);
    expect(create).not.toHaveBeenCalled();
  });
});
