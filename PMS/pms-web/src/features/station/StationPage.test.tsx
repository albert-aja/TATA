import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const getStation = vi.fn();
const startWo = vi.fn();
const completeWo = vi.fn();
const executeWo = vi.fn();
const getWo = vi.fn();
const startDt = vi.fn();
const stopDt = vi.fn();

vi.mock("./api", () => ({ stationApi: { get: (id: string) => getStation(id) } }));
vi.mock("../shifts/api", () => ({
  shiftsApi: {
    workstations: vi.fn().mockResolvedValue([{ id: "ws1", factoryId: "fa", code: "LINE-1", name: "Assembly 1", type: "LINE", active: true }]),
  },
}));
vi.mock("../wo/api", () => ({
  woApi: {
    get: (id: string) => getWo(id),
    start: (id: string, k: string) => startWo(id, k),
    complete: (id: string, k: string) => completeWo(id, k),
    execute: (id: string, kind: string, k: string, b: unknown) => executeWo(id, kind, k, b),
  },
}));
vi.mock("../downtime/api", () => ({
  downtimeApi: {
    start: (k: string, b: unknown) => startDt(k, b),
    stop: (id: string, k: string, b: unknown) => stopDt(id, k, b),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import StationPage from "./StationPage";

function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "u", fullName: "U", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}

describe("StationPage", () => {
  beforeEach(() => {
    getStation.mockReset().mockResolvedValue({
      workstation: { id: "ws1", factoryId: "fa", code: "LINE-1", name: "Assembly 1", type: "LINE", active: true },
      currentShift: { id: "s1", code: "DAY-1", name: "Day Shift", startTime: "06:00:00", endTime: "14:00:00", breakMinutes: 30, crossesMidnight: false },
      workOrders: [
        { id: "wo1", no: "WO-001", itemId: "fg1", itemCode: "TABLE-01", itemName: "Table", plannedQty: 10, completedBaseQty: 4, scrapQty: 1, uom: "PCS", status: "IN_PROGRESS", priority: 1, outputWarehouseId: "wh1", operationSeq: 10, operationName: "Assemble" },
      ],
      openDowntime: null,
      downtimeCategories: [{ id: "c1", code: "MECH", name: "Mechanical", planned: false, active: true }],
    });
    getWo.mockReset().mockResolvedValue({
      id: "wo1", no: "WO-001", outputWarehouseId: "wh1",
      requirements: [{ lineNo: 1, componentItemId: "rm1", componentCode: "SCREW", componentName: "Screw" }],
    });
    startWo.mockReset().mockResolvedValue({});
    completeWo.mockReset().mockResolvedValue({});
    executeWo.mockReset().mockResolvedValue({});
    startDt.mockReset().mockResolvedValue({});
    stopDt.mockReset().mockResolvedValue({});
  });

  it("renders active work order and hides write actions when view-only", async () => {
    as(["WO_VIEW", "DOWNTIME_VIEW"]);
    renderWithProviders(<StationPage />);
    expect(await screen.findByText("WO-001")).toBeInTheDocument();
    expect(screen.getByText(/DAY-1/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /record output/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /start downtime/i })).not.toBeInTheDocument();
  });

  it("executes output, scrap, complete, and downtime start with Idempotency-Key", async () => {
    as(["WO_VIEW", "WO_EXECUTE", "DOWNTIME_VIEW", "DOWNTIME_RECORD"]);
    renderWithProviders(<StationPage />);
    await screen.findByText("WO-001");

    await userEvent.click(screen.getByRole("button", { name: /record output/i }));
    await vi.waitFor(() => expect(executeWo).toHaveBeenCalledWith("wo1", "outputs", expect.any(String), expect.objectContaining({ qty: 1, warehouseId: "wh1" })));

    await userEvent.click(screen.getByRole("button", { name: /record scrap/i }));
    await vi.waitFor(() => expect(executeWo).toHaveBeenCalledWith("wo1", "scraps", expect.any(String), expect.objectContaining({
      lines: [expect.objectContaining({ lineNo: 1, qty: 1, reasonCode: "PROCESS_DEFECT" })],
    })));

    await userEvent.click(screen.getByRole("button", { name: /start downtime/i }));
    await vi.waitFor(() => expect(startDt).toHaveBeenCalledWith(expect.any(String), expect.objectContaining({ workstationId: "ws1", categoryCode: "MECH", woId: "wo1" })));

    await userEvent.click(screen.getByRole("button", { name: /complete wo/i }));
    await vi.waitFor(() => expect(completeWo).toHaveBeenCalledWith("wo1", expect.any(String)));
  });
});
