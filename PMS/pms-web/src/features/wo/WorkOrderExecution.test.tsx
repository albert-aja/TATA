import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const get = vi.fn();
const execute = vi.fn();
const complete = vi.fn();
const start = vi.fn();
const genealogy = vi.fn();
const movements = vi.fn();
const reservations = vi.fn();
const reserve = vi.fn();
const releaseReservations = vi.fn();
const defects = vi.fn();
const recordDefect = vi.fn();
const trace = vi.fn();
vi.mock("./api", () => ({
  woApi: {
    get: (id: string) => get(id),
    execute: (id: string, kind: string, key: string, body: unknown) => execute(id, kind, key, body),
    complete: (id: string, key?: string) => complete(id, key),
    start: (id: string, key: string) => start(id, key),
    genealogy: (id: string) => genealogy(id),
    movements: (id: string) => movements(id),
    reservations: (id: string) => reservations(id),
    reserve: (id: string, body?: unknown) => reserve(id, body),
    releaseReservations: (id: string, reason?: string) => releaseReservations(id, reason),
    defects: (id: string) => defects(id),
    recordDefect: (id: string, key: string, body: unknown) => recordDefect(id, key, body),
    trace: (params: unknown) => trace(params),
    update: vi.fn(), release: vi.fn(), hold: vi.fn(), resume: vi.fn(), cancel: vi.fn(),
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
      { factoryId: "fa", warehouseId: "wh", binId: "bin1", itemId: "c1", itemCode: "SCREW", itemName: "Screw", baseUom: "PCS", lotId: "lot1", lotNo: "L-1", expiresAt: null, inventoryClass: "RAW", qtyOnHand: 40, qtyReserved: 5, qtyAvailable: 35 },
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
  requirements: [{ lineNo: 1, componentItemId: "c1", componentCode: "SCREW", componentName: "Screw", requiredQty: 20, uom: "PCS", issueMethod: "MANUAL", optional: false, reservedQty: 5, issuedQty: 10, consumedQty: 0, returnedQty: 0, scrappedQty: 0 }],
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
    start.mockReset().mockResolvedValue(wo("IN_PROGRESS"));
    reservations.mockReset().mockResolvedValue([
      { id: "r1", factoryId: "fa", warehouseId: "wh", binId: "bin1", itemId: "c1", itemCode: "SCREW", itemName: "Screw", baseUom: "PCS",
        lotId: "lot1", lotNo: "L-1", lotExpiresAt: null, inventoryClass: "RAW", qtyReserved: 5, qtyFulfilled: 0, qtyRemaining: 5, status: "ACTIVE",
        sourceDocType: "WORK_ORDER", sourceDocId: "w1", sourceLineId: "rl1", createdAt: "2026-12-12T01:00:00Z", releasedAt: null, releaseReason: null },
    ]);
    reserve.mockReset().mockResolvedValue({ workOrder: wo("IN_PROGRESS"), reservations: [], shortages: [] });
    releaseReservations.mockReset().mockResolvedValue(wo("IN_PROGRESS"));
    defects.mockReset().mockResolvedValue([
      { id: "d1", docNo: "WODEF/FA/12/2026/0001", operationSeq: null, itemId: "i1", itemCode: "TABLE-01", lotId: null, lotNo: null, qty: 1, uom: "PCS",
        defectCode: "SCRATCH", severity: "MAJOR", note: "edge", serials: [], recordedBy: "u", recordedAt: "2026-12-12T02:00:00Z" },
    ]);
    recordDefect.mockReset().mockResolvedValue({
      duplicate: false,
      workOrder: wo("IN_PROGRESS"),
      defect: { id: "d2", docNo: "WODEF/FA/12/2026/0002", operationSeq: null, itemId: "i1", itemCode: "TABLE-01", lotId: null, lotNo: null, qty: 1, uom: "PCS",
        defectCode: "DENT", severity: "MINOR", note: null, serials: [], recordedBy: "u", recordedAt: "2026-12-12T02:05:00Z" },
    });
    trace.mockReset().mockResolvedValue([
      {
        workOrderId: "w1", workOrderNo: "WO/FA/12/2026/0001", factoryId: "fa", role: "OUTPUT", qty: 4,
        outputs: [],
        inputs: [{ componentItemId: "c1", componentCode: "SCREW", lotId: "lot1", lotNo: "L-1", issuedQty: 10, returnedQty: 0, consumedQty: 10, scrappedQty: 0, serials: [], pallets: [] }],
      },
    ]);
    movements.mockReset().mockResolvedValue([
      { id: "m1", kind: "ISSUE", docNo: "WOISS/FA/12/2026/0001", lineNo: 1, itemId: "c1", itemCode: "SCREW", lotId: "lot1", lotNo: "L-1", qty: 10, uom: "PCS", warehouseId: "wh", binId: "bin1", ledgerId: "led", reasonCode: null, serials: [], recordedBy: "u", recordedAt: "2026-12-12T02:00:00Z" },
    ]);
    genealogy.mockReset().mockResolvedValue({
      workOrderId: "w1", workOrderNo: "WO/FA/12/2026/0001",
      inputs: [{ componentItemId: "c1", componentCode: "SCREW", lotId: "lot1", lotNo: "L-1", issuedQty: 10, returnedQty: 0, consumedQty: 0, scrappedQty: 0, serials: [], pallets: [] }],
      outputs: [{ itemId: "i1", itemCode: "TABLE-01", lotId: "fg1", lotNo: "FG-1", qty: 4, serials: ["TATA-FG-000001"], pallets: [{ palletId: "p1", code: "000614141000000018", warehouseId: "wh", binId: "bin1", status: "OPEN" }] }],
    });
  });

  it("shows execution buttons only with WO_EXECUTE on a released or in-progress order", async () => {
    as(["WO_VIEW"]);
    const first = open();
    await screen.findByText("WO/FA/12/2026/0001");
    expect(screen.queryByRole("button", { name: /issue material|record output|record defect|complete/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /reserve material|release reservations/i })).not.toBeInTheDocument();
    first.unmount();
    as(["WO_VIEW", "WO_EXECUTE", "WO_RESERVE"]);
    const second = open();
    expect(await screen.findByRole("button", { name: /issue material/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /record defect/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /reserve material/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /release reservations/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^complete$/i })).toBeInTheDocument();
    second.unmount();
    get.mockResolvedValue(wo("ON_HOLD"));
    open();
    await screen.findByText("WO/FA/12/2026/0001");
    expect(screen.queryByRole("button", { name: /issue material/i })).not.toBeInTheDocument();
  });

  it("shows movements, reservations, defects and genealogy with serials and pallets", async () => {
    as(["WO_VIEW"]);
    open();
    expect(await screen.findByText("WOISS/FA/12/2026/0001")).toBeInTheDocument();
    expect(screen.getByText("WODEF/FA/12/2026/0001")).toBeInTheDocument();
    expect(screen.getByText("ACTIVE")).toBeInTheDocument();
    const gen = await screen.findByLabelText("Genealogy");
    expect(gen).toHaveTextContent(/In: SCREW lot L-1 – issued 10/);
    expect(gen).toHaveTextContent(/Out: TABLE-01 lot FG-1 – 4/);
    expect(gen).toHaveTextContent(/TATA-FG-000001/);
    expect(gen).toHaveTextContent(/000614141000000018/);
  });

  it("issues from available stock with an Idempotency-Key and reuses the key after a failure", async () => {
    execute.mockRejectedValueOnce({ response: { status: 422, data: { code: "LOT_EXPIRED", message: "Line 1: Lot L-1 is expired and cannot be issued" } } });
    as(["WO_VIEW", "WO_EXECUTE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /issue material/i }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.click(within(dialog).getByLabelText("Warehouse"));
    await userEvent.click(await screen.findByRole("option", { name: /RM – Raw store/ }));
    await userEvent.click(within(dialog).getByLabelText("Component"));
    await userEvent.click(await screen.findByRole("option", { name: /1 – SCREW/ }));
    await userEvent.click(await within(dialog).findByLabelText("Source stock"));
    await userEvent.click(await screen.findByRole("option", { name: /Lot L-1 – 35 available/ }));
    await userEvent.type(within(dialog).getByLabelText("Qty line 1"), "5");
    await userEvent.click(within(dialog).getByRole("button", { name: /^issue$/i }));
    expect(await within(dialog).findByText(/expired/)).toBeInTheDocument();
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

  it("records output with optional serials and shows the server message on failure", async () => {
    execute.mockRejectedValueOnce({ response: { status: 422, data: { message: "Output would bring the total above the limit" } } });
    as(["WO_VIEW", "WO_EXECUTE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /record output/i }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.type(within(dialog).getByLabelText("Quantity"), "2");
    await userEvent.type(within(dialog).getByLabelText("Lot number"), "FG-9");
    await userEvent.type(within(dialog).getByLabelText(/Serial numbers/i), "SN-1, SN-2");
    await userEvent.click(within(dialog).getByRole("button", { name: /record output/i }));
    expect(await within(dialog).findByText(/above the limit/)).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole("button", { name: /record output/i }));
    await waitFor(() => expect(execute).toHaveBeenCalledTimes(2));
    expect(execute.mock.calls[0][1]).toBe("outputs");
    expect(execute.mock.calls[0][3]).toEqual({ warehouseId: "wh", qty: 2, lotNo: "FG-9", serials: ["SN-1", "SN-2"] });
  });

  it("starts a released order, reserves/releases reservations, records a defect, and traces by serial", async () => {
    get.mockResolvedValue(wo("RELEASED"));
    as(["WO_VIEW", "WO_EXECUTE", "WO_RESERVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^start$/i }));
    await waitFor(() => expect(start).toHaveBeenCalledWith("w1", expect.stringMatching(/^[0-9a-f-]{36}$/)));

    await userEvent.click(screen.getByRole("button", { name: /reserve material/i }));
    await waitFor(() => expect(reserve).toHaveBeenCalledWith("w1", undefined));

    await userEvent.click(screen.getByRole("button", { name: /release reservations/i }));
    await waitFor(() => expect(releaseReservations).toHaveBeenCalledWith("w1", undefined));

    await userEvent.click(screen.getByRole("button", { name: /record defect/i }));
    const defDialog = await screen.findByRole("dialog");
    await userEvent.type(within(defDialog).getByLabelText("Defect code"), "DENT");
    await userEvent.type(within(defDialog).getByLabelText("Quantity"), "1");
    await userEvent.click(within(defDialog).getByRole("button", { name: /save defect/i }));
    await waitFor(() => expect(recordDefect).toHaveBeenCalledWith("w1", expect.stringMatching(/^[0-9a-f-]{36}$/), {
      defectCode: "DENT", severity: "MINOR", qty: 1,
    }));

    await userEvent.click(screen.getByRole("button", { name: /trace lot \/ serial \/ pallet/i }));
    const traceDialog = await screen.findByRole("dialog");
    await userEvent.type(within(traceDialog).getByLabelText("Code / value"), "TATA-FG-000001");
    await userEvent.click(within(traceDialog).getByRole("button", { name: /^search$/i }));
    await waitFor(() => expect(trace).toHaveBeenCalled());
    expect(await within(traceDialog).findByText(/WO\/FA\/12\/2026\/0001/)).toBeInTheDocument();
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
