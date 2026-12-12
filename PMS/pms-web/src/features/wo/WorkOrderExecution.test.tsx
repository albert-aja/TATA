import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const get = vi.fn();
const execute = vi.fn();
const complete = vi.fn();
const genealogy = vi.fn();
const movements = vi.fn();
vi.mock("./api", () => ({
  woApi: {
    get: (id: string) => get(id), execute: (id: string, kind: string, key: string, body: unknown) => execute(id, kind, key, body), complete: (id: string) => complete(id),
    genealogy: (id: string) => genealogy(id), movements: (id: string) => movements(id), update: vi.fn(), release: vi.fn(), hold: vi.fn(), resume: vi.fn(), cancel: vi.fn(),
  },
}));
vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([]),
    warehousesOfFactory: vi.fn().mockResolvedValue([{ id: "wh", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]),
    bins: vi.fn().mockResolvedValue([{ id: "bin1", warehouseId: "wh", code: "A-01" }]),
  },
}));
vi.mock("../inventory/api", () => ({
  inventoryApi: {
    stock: vi.fn().mockResolvedValue([
      { factoryId: "fa", warehouseId: "wh", binId: "bin1", itemId: "c1", itemCode: "SCREW", itemName: "Screw", baseUom: "PCS", lotId: "lot1", lotNo: "L-1", expiresAt: null, inventoryClass: "RAW", qtyOnHand: 40 },
    ]),
  },
}));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import WorkOrderDetailPage from "./WorkOrderDetailPage";

const wo = (status: string, over: object = {}) => ({
  id: "w1", no: "WO/FA/12/2026/0001", factoryId: "fa", itemId: "i1", itemCode: "TABLE-01", itemName: "Dining table", plannedQty: 10, uom: "PCS", plannedBaseQty: 10, status,
  plannedStart: null, plannedEnd: null, priority: 5, outputWarehouseId: "wh", bomVersionId: "bv", routingVersionId: null, releasedBy: null, releasedAt: null, statusReason: null,
  createdBy: "u", createdAt: "2026-12-12T00:00:00Z", version: 1, completedBaseQty: 0, actualStart: null, actualEnd: null, operations: [],
  requirements: [{ lineNo: 1, componentItemId: "c1", componentCode: "SCREW", componentName: "Screw", requiredQty: 20, uom: "PCS", issueMethod: "MANUAL", optional: false, issuedQty: 10, consumedQty: 0, returnedQty: 0, scrappedQty: 0 }],
  history: [{ fromStatus: null, toStatus: "DRAFT", reason: null, changedBy: "u", changedAt: "2026-12-12T01:02:00Z" }], ...over,
});
const result = (duplicate = false) => ({ duplicate, workOrder: wo("IN_PROGRESS"), movements: [] });

function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "u", fullName: "U", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<WorkOrderDetailPage />, { path: "/work-orders/:id", url: "/work-orders/w1" });

describe("WorkOrderDetailPage execution", () => {
  beforeEach(() => {
    get.mockReset().mockResolvedValue(wo("IN_PROGRESS"));
    execute.mockReset().mockResolvedValue(result());
    complete.mockReset().mockResolvedValue(wo("COMPLETED"));
    movements.mockReset().mockResolvedValue([
      { id: "m1", kind: "ISSUE", docNo: "WOISS/FA/12/2026/0001", lineNo: 1, itemId: "c1", itemCode: "SCREW", lotId: "lot1", lotNo: "L-1", qty: 10, uom: "PCS", warehouseId: "wh", binId: "bin1", ledgerId: "led", reasonCode: null, serials: [], recordedBy: "u", recordedAt: "2026-12-12T02:00:00Z" },
    ]);
    genealogy.mockReset().mockResolvedValue({
      workOrderId: "w1", workOrderNo: "WO/FA/12/2026/0001",
      inputs: [{ componentItemId: "c1", componentCode: "SCREW", lotId: "lot1", lotNo: "L-1", issuedQty: 10, returnedQty: 0, consumedQty: 0, scrappedQty: 0 }],
      outputs: [{ itemId: "i1", itemCode: "TABLE-01", lotId: "fg1", lotNo: "FG-1", qty: 4 }],
    });
  });

  it("shows execution buttons only with WO_EXECUTE on a released or in-progress order", async () => {
    as(["WO_VIEW"]);
    const first = open();
    await screen.findByText("WO/FA/12/2026/0001");
    expect(screen.queryByRole("button", { name: /issue material|record output|complete/i })).not.toBeInTheDocument();
    first.unmount();
    as(["WO_VIEW", "WO_EXECUTE"]);
    const second = open();
    expect(await screen.findByRole("button", { name: /issue material/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^complete$/i })).toBeInTheDocument();
    second.unmount();
    get.mockResolvedValue(wo("ON_HOLD"));
    open();
    await screen.findByText("WO/FA/12/2026/0001");
    expect(screen.queryByRole("button", { name: /issue material/i })).not.toBeInTheDocument();
  });

  it("shows movements and genealogy", async () => {
    as(["WO_VIEW"]);
    open();
    expect(await screen.findByText("WOISS/FA/12/2026/0001")).toBeInTheDocument();
    const gen = await screen.findByLabelText("Genealogy");
    expect(gen).toHaveTextContent(/In: SCREW lot L-1 – issued 10/);
    expect(gen).toHaveTextContent(/Out: TABLE-01 lot FG-1 – 4/);
  });

  it("issues from a chosen stock row with an Idempotency-Key and reuses the key after a failure", async () => {
    execute.mockRejectedValueOnce({ response: { status: 422, data: { message: "Line 1: Insufficient stock for SCREW in this location" } } });
    as(["WO_VIEW", "WO_EXECUTE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /issue material/i }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.click(within(dialog).getByLabelText("Warehouse"));
    await userEvent.click(await screen.findByRole("option", { name: /RM – Raw store/ }));
    await userEvent.click(within(dialog).getByLabelText("Component"));
    await userEvent.click(await screen.findByRole("option", { name: /1 – SCREW/ }));
    await userEvent.click(await within(dialog).findByLabelText("Source stock"));
    await userEvent.click(await screen.findByRole("option", { name: /Lot L-1 – 40 on hand/ }));
    await userEvent.type(within(dialog).getByLabelText("Qty line 1"), "5");
    await userEvent.click(within(dialog).getByRole("button", { name: /^issue$/i }));
    expect(await within(dialog).findByText(/Insufficient stock/)).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole("button", { name: /^issue$/i }));
    await waitFor(() => expect(execute).toHaveBeenCalledTimes(2));
    const [, kind, key1, body] = execute.mock.calls[0] as [string, string, string, { warehouseId: string; lines: { lineNo: number; qty: number; binId?: string; lotId?: string }[] }];
    expect(kind).toBe("issues");
    expect(key1).toMatch(/^[0-9a-f-]{36}$/);
    expect(execute.mock.calls[1][2]).toBe(key1);
    expect(body).toEqual({ warehouseId: "wh", lines: [{ lineNo: 1, qty: 5, binId: "bin1", lotId: "lot1" }] });
  });

  it("requires a reason for scrap and offers only lots that are with the order", async () => {
    as(["WO_VIEW", "WO_EXECUTE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /record scrap/i }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.click(within(dialog).getByLabelText("Component"));
    await userEvent.click(await screen.findByRole("option", { name: /1 – SCREW/ }));
    await userEvent.click(await within(dialog).findByLabelText("Lot"));
    await userEvent.click(await screen.findByRole("option", { name: /L-1 – 10 with order/ }));
    await userEvent.type(within(dialog).getByLabelText("Qty line 1"), "2");
    await userEvent.click(within(dialog).getByRole("button", { name: /^record scrap$/i }));
    expect(await within(dialog).findByText("Required")).toBeInTheDocument();
    expect(execute).not.toHaveBeenCalled();
    await userEvent.type(within(dialog).getByLabelText("Reason"), "DAMAGED");
    await userEvent.click(within(dialog).getByRole("button", { name: /^record scrap$/i }));
    await waitFor(() => expect(execute).toHaveBeenCalled());
    expect(execute.mock.calls[0][1]).toBe("scraps");
    expect(execute.mock.calls[0][3]).toEqual({ lines: [{ lineNo: 1, qty: 2, lotId: "lot1", reasonCode: "DAMAGED" }] });
  });

  it("records output into the order's output warehouse and shows the server message on failure", async () => {
    execute.mockRejectedValueOnce({ response: { status: 422, data: { message: "Output would bring the total above the limit" } } });
    as(["WO_VIEW", "WO_EXECUTE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /record output/i }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.type(within(dialog).getByLabelText("Quantity"), "4");
    await userEvent.type(within(dialog).getByLabelText("Lot number"), "FG-9");
    await userEvent.click(within(dialog).getByRole("button", { name: /record output/i }));
    expect(await within(dialog).findByText(/above the limit/)).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole("button", { name: /record output/i }));
    await waitFor(() => expect(execute).toHaveBeenCalledTimes(2));
    expect(execute.mock.calls[0][1]).toBe("outputs");
    expect(execute.mock.calls[0][3]).toEqual({ warehouseId: "wh", qty: 4, lotNo: "FG-9" });
  });

  it("completes an in-progress order and surfaces a server error", async () => {
    complete.mockRejectedValueOnce({ response: { status: 422, data: { message: "Material is still in progress: SCREW (10 PCS)" } } });
    as(["WO_VIEW", "WO_EXECUTE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^complete$/i }));
    expect(await screen.findByText(/Material is still in progress/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /^complete$/i }));
    await waitFor(() => expect(complete).toHaveBeenCalledTimes(2));
  });
});
