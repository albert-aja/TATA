import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const get = vi.fn();
const release = vi.fn();
const hold = vi.fn();
const resume = vi.fn();
const cancel = vi.fn();
vi.mock("./api", () => ({
  woApi: {
    get: (id: string) => get(id), release: (id: string) => release(id), hold: (id: string, r: string) => hold(id, r),
    resume: (id: string) => resume(id), cancel: (id: string, r: string) => cancel(id, r), update: vi.fn(),
    movements: vi.fn().mockResolvedValue([]), genealogy: vi.fn().mockResolvedValue({ workOrderId: "w1", workOrderNo: "x", inputs: [], outputs: [] }),
    complete: vi.fn(), execute: vi.fn(), start: vi.fn(),
    reservations: vi.fn().mockResolvedValue([]), reserve: vi.fn(), releaseReservations: vi.fn(),
    defects: vi.fn().mockResolvedValue([]), recordDefect: vi.fn(), trace: vi.fn().mockResolvedValue([]),
  },
}));
vi.mock("../org/api", () => ({ orgApi: { factories: vi.fn().mockResolvedValue([]), warehousesOfFactory: vi.fn().mockResolvedValue([]) } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import WorkOrderDetailPage from "./WorkOrderDetailPage";

const wo = (status: string, over: object = {}) => ({
  id: "w1", no: "WO/FA/12/2026/0001", factoryId: "fa", itemId: "i1", itemCode: "TABLE-01", itemName: "Dining table", plannedQty: 100, uom: "PCS", plannedBaseQty: 100, status,
  plannedStart: "2026-12-20", plannedEnd: null, priority: 3, outputWarehouseId: null, bomVersionId: status === "DRAFT" ? null : "bv", routingVersionId: null,
  releasedBy: null, releasedAt: null, statusReason: null, createdBy: "u", createdAt: "2026-12-12T00:00:00Z", version: 1, completedBaseQty: 0, actualStart: null, actualEnd: null,
  operations: status === "DRAFT" ? [] : [
    { seq: 10, name: "Cut", workstationType: "CUTTING", workstationId: "w", workstationCode: "CUT1", status: "PENDING", qcRequired: true, plannedMinutes: 155 },
    { seq: 20, name: "Pack", workstationType: "PACKING", workstationId: null, workstationCode: null, status: "PENDING", qcRequired: false, plannedMinutes: 50 },
  ],
  requirements: status === "DRAFT" ? [] : [{ lineNo: 1, componentItemId: "c", componentCode: "SCREW", componentName: "Screw", requiredQty: 246.9136, uom: "PCS", issueMethod: "MANUAL", optional: false, reservedQty: 0, issuedQty: 0, consumedQty: 0, returnedQty: 0, scrappedQty: 0 }],
  history: [{ fromStatus: null, toStatus: "DRAFT", reason: null, changedBy: "u", changedAt: "2026-12-12T01:02:00Z" }],
  ...over,
});

function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "u", fullName: "U", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<WorkOrderDetailPage />, { path: "/work-orders/:id", url: "/work-orders/w1" });

describe("WorkOrderDetailPage", () => {
  beforeEach(() => {
    [release, hold, resume, cancel].forEach((m) => m.mockReset().mockResolvedValue(wo("RELEASED")));
    get.mockReset().mockResolvedValue(wo("RELEASED"));
  });

  it("shows requirements, operations (flagging a missing workstation) and history", async () => {
    as(["WO_VIEW"]);
    open();
    expect(await screen.findByText("WO/FA/12/2026/0001")).toBeInTheDocument();
    expect(screen.getByText(/SCREW – Screw/)).toBeInTheDocument();
    expect(screen.getByText("246.9136 PCS")).toBeInTheDocument();
    expect(screen.getByText("CUT1")).toBeInTheDocument();
    expect(screen.getByText(/No PACKING assigned/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /release|put on hold|cancel work order|edit/i })).not.toBeInTheDocument();
  });

  it("offers Release and Edit on a draft only with the right permissions", async () => {
    get.mockResolvedValue(wo("DRAFT"));
    as(["WO_VIEW", "WO_MANAGE"]);
    const first = open();
    expect(await screen.findByRole("button", { name: /^edit/i })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^release/i })).not.toBeInTheDocument();
    expect(screen.getByText(/frozen from the approved BOM/i)).toBeInTheDocument();
    first.unmount();
    as(["WO_VIEW", "WO_MANAGE", "WO_RELEASE"]);
    open();
    expect(await screen.findByRole("button", { name: /^release/i })).toBeInTheDocument();
  });

  it("releases a draft and shows a server error when it fails", async () => {
    get.mockResolvedValue(wo("DRAFT"));
    release.mockRejectedValue({ response: { status: 422, data: { message: "Item TABLE-01 has no approved BOM" } } });
    as(["WO_VIEW", "WO_RELEASE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^release/i }));
    expect(await screen.findByText(/has no approved BOM/)).toBeInTheDocument();
    expect(release).toHaveBeenCalledWith("w1");
  });

  it("requires a reason to put on hold and sends it", async () => {
    as(["WO_VIEW", "WO_MANAGE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /put on hold/i }));
    await userEvent.click(screen.getByRole("button", { name: /confirm hold/i }));
    expect(await screen.findByText(/reason is required/i)).toBeInTheDocument();
    expect(hold).not.toHaveBeenCalled();
    await userEvent.type(screen.getByLabelText(/reason \(required\)/i), "material late");
    await userEvent.click(screen.getByRole("button", { name: /confirm hold/i }));
    await waitFor(() => expect(hold).toHaveBeenCalledWith("w1", "material late"));
  });

  it("resumes a work order on hold and cancels with a reason", async () => {
    get.mockResolvedValue(wo("ON_HOLD"));
    as(["WO_VIEW", "WO_MANAGE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^resume/i }));
    await waitFor(() => expect(resume).toHaveBeenCalledWith("w1"));
    await userEvent.click(screen.getByRole("button", { name: /cancel work order/i }));
    await userEvent.type(screen.getByLabelText(/reason \(required\)/i), "customer cancelled");
    await userEvent.click(screen.getByRole("button", { name: /confirm cancel/i }));
    await waitFor(() => expect(cancel).toHaveBeenCalledWith("w1", "customer cancelled"));
  });
});
