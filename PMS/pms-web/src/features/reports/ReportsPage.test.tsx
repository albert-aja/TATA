import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { useAuthStore } from "../../store/authStore";
import ReportsPage from "./ReportsPage";

const mockReportsApi = vi.hoisted(() => ({
  inventory: vi.fn(),
  dispatch: vi.fn(),
  production: vi.fn(),
  oee: vi.fn(),
  quality: vi.fn(),
  costVariances: vi.fn(),
  downloadCsv: vi.fn(),
}));

vi.mock("./api", () => ({ reportsApi: mockReportsApi }));
vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([{ id: "f1", code: "FA", name: "Factory A" }]),
  },
}));

function setUser(permissions: string[]) {
  useAuthStore.getState().setProfile({
    id: "u1",
    fullName: "Analyst",
    email: "rep@pms.local",
    permissions,
    orgWidePermissions: permissions,
    grants: [],
  });
  useAuthStore.getState().setLoaded(true);
}

describe("Phase 5c Operational Reports Page", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    cleanup();
    mockReportsApi.inventory.mockResolvedValue({
      factoryId: null,
      totalOnHandBase: 25,
      totalReservedBase: 5,
      totalAvailableBase: 20,
      totalQuarantinedBase: 0,
      totalExpiredBase: 0,
      rows: [
        {
          factoryId: "f1",
          itemId: "i1",
          itemCode: "FG-1",
          itemName: "Motor",
          baseUom: "PCS",
          inventoryClass: "FG",
          onHandBase: 25,
          reservedBase: 5,
          availableBase: 20,
          quarantinedBase: 0,
          expiredBase: 0,
          lotCount: 2,
        },
      ],
    });
    mockReportsApi.oee.mockResolvedValue({
      factoryId: null,
      from: "2026-12-06",
      to: "2026-12-13",
      computedWorkstations: 1,
      insufficientDataWorkstations: 1,
      workstations: [
        {
          workstationId: "ws1",
          workstationCode: "WS-1",
          workstationName: "Assembly 1",
          workstationType: "ASSEMBLY",
          plannedShiftMinutes: 480,
          unplannedDowntimeMinutes: 48,
          plannedDowntimeMinutes: 0,
          goodQtyBase: 410,
          defectQtyBase: 22,
          dataStatus: "COMPUTED",
          insufficientReason: null,
          availabilityPct: 90.0,
          performancePct: 90.0,
          qualityPct: 94.9,
          oeePct: 76.9,
        },
        {
          workstationId: "ws2",
          workstationCode: "WS-2",
          workstationName: "Pack 2",
          workstationType: "PACKING",
          plannedShiftMinutes: 0,
          unplannedDowntimeMinutes: 0,
          plannedDowntimeMinutes: 0,
          goodQtyBase: 0,
          defectQtyBase: 0,
          dataStatus: "INSUFFICIENT_DATA",
          insufficientReason: "No shift calendar coverage in period",
          availabilityPct: null,
          performancePct: null,
          qualityPct: null,
          oeePct: null,
        },
      ],
    });
    mockReportsApi.downloadCsv.mockResolvedValue(undefined);
  });

  function renderPage() {
    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    return render(
      <QueryClientProvider client={qc}>
        <MemoryRouter>
          <ReportsPage />
        </MemoryRouter>
      </QueryClientProvider>,
    );
  }

  it("gates tabs by domain permission and hides Export CSV without REPORT_EXPORT", async () => {
    setUser(["REPORT_VIEW", "INV_VIEW"]);
    renderPage();

    expect(await screen.findByText("FG-1 – Motor")).toBeTruthy();
    expect(screen.queryByRole("tab", { name: "OEE-lite" })).toBeNull();
    expect(screen.queryByRole("tab", { name: "Cost variance" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Export CSV" })).toBeNull();
  });

  it("displays OEE-lite computed and insufficient-data workstations and downloads CSV", async () => {
    setUser(["REPORT_VIEW", "REPORT_EXPORT", "WO_VIEW"]);
    renderPage();

    await userEvent.click(await screen.findByRole("tab", { name: "OEE-lite" }));

    expect(await screen.findByText("76.9%")).toBeTruthy();
    expect(screen.getAllByText("Insufficient data").length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText("No shift calendar coverage in period")).toBeTruthy();

    await userEvent.click(screen.getByRole("button", { name: "Export CSV" }));
    await waitFor(() => expect(mockReportsApi.downloadCsv).toHaveBeenCalledWith(
      "/api/v1/reports/oee.csv",
      expect.objectContaining({ factoryId: undefined }),
      "oee-lite-report.csv",
    ));
  });
});
