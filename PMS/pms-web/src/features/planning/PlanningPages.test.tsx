import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { useAuthStore } from "../../store/authStore";
import ProductionPlanDetailPage from "./ProductionPlanDetailPage";
import ProductionPlanListPage from "./ProductionPlanListPage";
import ScheduleBoardPage from "./ScheduleBoardPage";

const mockPlanningApi = vi.hoisted(() => ({
  plans: vi.fn(),
  plan: vi.fn(),
  readiness: vi.fn(),
  confirmPlan: vi.fn(),
  generateWorkOrders: vi.fn(),
  schedule: vi.fn(),
  rescheduleWorkOrder: vi.fn(),
}));

vi.mock("./api", () => ({ planningApi: mockPlanningApi }));
vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([{ id: "f1", code: "FA", name: "Factory A" }]),
    warehouses: vi.fn().mockResolvedValue([{ id: "w1", code: "W1", name: "Warehouse 1" }]),
  },
}));
vi.mock("../items/api", () => ({
  itemsApi: {
    list: vi.fn().mockResolvedValue([{ id: "i1", code: "FG-1", name: "Motor", kind: "FINISHED_GOOD", baseUom: "PCS" }]),
  },
}));
vi.mock("../shifts/api", () => ({
  shiftsApi: {
    workstations: vi.fn().mockResolvedValue([{ id: "ws1", code: "CUT1", name: "Cutter 1", type: "CUTTING", active: true }]),
  },
}));

function setUser(permissions: string[]) {
  useAuthStore.getState().setProfile({
    id: "u1",
    fullName: "Planner",
    email: "plan@pms.local",
    permissions,
    orgWidePermissions: permissions,
    grants: [],
  });
  useAuthStore.getState().setLoaded(true);
}

describe("Phase 5b Planning Pages", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    cleanup();
    mockPlanningApi.plans.mockResolvedValue([
      {
        id: "pl1",
        no: "PP/FA/12/2026/0001",
        factoryId: "f1",
        name: "Week 50 Run",
        periodFrom: "2026-12-14",
        periodTo: "2026-12-20",
        status: "DRAFT",
        lineCount: 1,
        createdAt: "2026-12-13T00:00:00Z",
      },
    ]);
    const samplePlan = {
      id: "pl1",
      no: "PP/FA/12/2026/0001",
      factoryId: "f1",
      name: "Week 50 Run",
      periodFrom: "2026-12-14",
      periodTo: "2026-12-20",
      status: "CONFIRMED",
      notes: null,
      confirmedBy: "u1",
      confirmedAt: "2026-12-13T01:00:00Z",
      closedBy: null,
      closedAt: null,
      statusReason: null,
      createdBy: "u1",
      createdAt: "2026-12-13T00:00:00Z",
      version: 1,
      lines: [
        {
          id: "ln1",
          lineNo: 1,
          itemId: "i1",
          itemCode: "FG-1",
          itemName: "Motor",
          baseUom: "PCS",
          plannedQty: 10,
          uom: "PCS",
          plannedBaseQty: 10,
          dueDate: "2026-12-18",
          priority: 4,
          source: "MANUAL",
          sourceRef: null,
          outputWarehouseId: null,
          notes: null,
          fgAvailableBaseQty: 2,
          convertedBaseQty: 0,
          remainingBaseQty: 10,
          workOrders: [],
        },
      ],
    };
    mockPlanningApi.plan.mockResolvedValue(samplePlan);
    mockPlanningApi.readiness.mockResolvedValue({
      planId: "pl1",
      planNo: "PP/FA/12/2026/0001",
      status: "CONFIRMED",
      ready: false,
      missingBomItemCodes: [],
      components: [
        {
          componentItemId: "rm1",
          componentCode: "RM-1",
          componentName: "Copper Coil",
          baseUom: "PCS",
          grossRequiredBaseQty: 20,
          onHandBaseQty: 8,
          reservedBaseQty: 3,
          availableBaseQty: 5,
          shortageBaseQty: 15,
        },
      ],
    });
    mockPlanningApi.generateWorkOrders.mockResolvedValue({
      plan: samplePlan,
      createdWorkOrders: [{ id: "wo1", no: "WO/FA/12/2026/0001", itemCode: "FG-1", itemName: "Motor", plannedQty: 10, uom: "PCS", status: "DRAFT" }],
    });
    mockPlanningApi.schedule.mockResolvedValue({
      factoryId: "f1",
      from: "2026-12-14",
      to: "2026-12-28",
      workstationLoads: [
        {
          workstationId: "ws1",
          workstationCode: "CUT1",
          workstationName: "Cutter 1",
          workstationType: "CUTTING",
          operationCount: 2,
          scheduledMinutes: 600,
          availableShiftMinutes: 480,
          utilizationPct: 125.0,
          overloaded: true,
        },
      ],
      workOrders: [
        {
          id: "wo1",
          no: "WO/FA/12/2026/0001",
          itemId: "i1",
          itemCode: "FG-1",
          itemName: "Motor",
          plannedQty: 10,
          uom: "PCS",
          status: "RELEASED",
          plannedStart: "2026-12-14",
          plannedEnd: "2026-12-18",
          priority: 4,
          version: 2,
          totalPlannedMinutes: 600,
          operations: [],
        },
      ],
    });
    mockPlanningApi.rescheduleWorkOrder.mockResolvedValue({ id: "wo1" });
  });

  function wrap(node: React.ReactElement, route = "/") {
    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    return render(
      <QueryClientProvider client={qc}>
        <MemoryRouter initialEntries={[route]}>{node}</MemoryRouter>
      </QueryClientProvider>,
    );
  }

  it("renders production plan list and shows create button only for PLAN_MANAGE", async () => {
    setUser(["PLAN_VIEW"]);
    wrap(<ProductionPlanListPage />);
    expect(await screen.findByText("PP/FA/12/2026/0001")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "New production plan" })).toBeNull();

    cleanup();
    setUser(["PLAN_VIEW", "PLAN_MANAGE"]);
    wrap(<ProductionPlanListPage />);
    expect(await screen.findByRole("button", { name: "New production plan" })).toBeTruthy();
  });

  it("renders plan detail readiness shortage and triggers work order generation", async () => {
    setUser(["PLAN_VIEW", "PLAN_MANAGE", "WO_MANAGE"]);
    wrap(
      <Routes>
        <Route path="/planning/plans/:id" element={<ProductionPlanDetailPage />} />
      </Routes>,
      "/planning/plans/pl1",
    );

    expect(await screen.findByText("RM-1 – Copper Coil")).toBeTruthy();
    expect(screen.getByText("15 PCS")).toBeTruthy();

    await userEvent.click(screen.getByRole("button", { name: "Generate work orders" }));
    await waitFor(() => expect(mockPlanningApi.generateWorkOrders).toHaveBeenCalledWith("pl1", {}));
  });

  it("renders workstation overload and supports rescheduling a work order", async () => {
    setUser(["PLAN_VIEW", "PLAN_MANAGE"]);
    wrap(<ScheduleBoardPage />);

    expect(await screen.findByText("Overloaded")).toBeTruthy();
    expect(screen.getByText("125%")).toBeTruthy();

    await userEvent.click(screen.getByRole("button", { name: "Reschedule" }));
    await userEvent.click(screen.getByRole("button", { name: "Save schedule" }));

    await waitFor(() => expect(mockPlanningApi.rescheduleWorkOrder).toHaveBeenCalledWith("wo1", {
      plannedStart: "2026-12-14",
      plannedEnd: "2026-12-18",
      priority: 4,
      version: 2,
    }));
  });
});
