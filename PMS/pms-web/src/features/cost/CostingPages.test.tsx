import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { useAuthStore } from "../../store/authStore";
import CostRatesPage from "./CostRatesPage";
import OverheadPoolsPage from "./OverheadPoolsPage";
import StandardCostDetailPage from "./StandardCostDetailPage";
import StandardCostListPage from "./StandardCostListPage";

const mockCostApi = vi.hoisted(() => ({
  rates: vi.fn(),
  createRate: vi.fn(),
  submitRate: vi.fn(),
  approveRate: vi.fn(),
  overheadPools: vi.fn(),
  overheadRules: vi.fn(),
  createOverheadPool: vi.fn(),
  standards: vi.fn(),
  standard: vi.fn(),
  approveStandard: vi.fn(),
}));

vi.mock("./api", () => ({ costApi: mockCostApi }));
vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([{ id: "f1", code: "FA", name: "Factory A" }]),
  },
}));
vi.mock("../shifts/api", () => ({
  shiftsApi: {
    workstations: vi.fn().mockResolvedValue([]),
  },
}));
vi.mock("../items/api", () => ({
  itemsApi: {
    list: vi.fn().mockResolvedValue([{ id: "i1", code: "FG-1", name: "Widget" }]),
  },
}));

function setUser(id: string, permissions: string[]) {
  useAuthStore.getState().setProfile({
    id,
    fullName: "Cost User",
    email: "cost@pms.local",
    permissions,
    orgWidePermissions: [],
    grants: [],
  });
  useAuthStore.getState().setLoaded(true);
}

function renderPage(ui: React.ReactElement, permissions: string[], route = "/") {
  cleanup();
  setUser("u1", permissions);
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={[route]}>
        <Routes>
          <Route path="*" element={ui} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("Phase 4d Costing Pages", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockCostApi.rates.mockResolvedValue([
      {
        id: "r1",
        factoryId: "f1",
        legalEntityId: "le1",
        rateType: "LABOR",
        ratePerHour: 50000,
        currency: "IDR",
        effectiveFrom: "2026-12-13",
        status: "SUBMITTED",
        version: 1,
      },
    ]);
    mockCostApi.overheadPools.mockResolvedValue([
      { id: "p1", factoryId: "f1", legalEntityId: "le1", code: "UTILITIES", name: "Utilities", active: true, version: 0 },
    ]);
    mockCostApi.overheadRules.mockResolvedValue([
      {
        id: "or1",
        poolId: "p1",
        factoryId: "f1",
        poolCode: "UTILITIES",
        poolName: "Utilities",
        ruleNo: 1,
        allocationBasis: "LABOR_HOURS",
        ratePerBasisUnit: 12000,
        currency: "IDR",
        effectiveFrom: "2026-12-13",
        status: "EFFECTIVE",
        version: 1,
      },
    ]);
    mockCostApi.standards.mockResolvedValue([
      {
        revisionId: "rev1",
        seriesId: "s1",
        factoryId: "f1",
        legalEntityId: "le1",
        itemId: "i1",
        itemCode: "FG-1",
        itemName: "Widget",
        baseUom: "PCS",
        currency: "IDR",
        revisionNo: 1,
        status: "SUBMITTED",
        kind: "REVISION",
        costingBasis: "MANUFACTURED",
        effectiveFrom: "2026-12-13",
        lotSizeBasis: 100,
        totalPerBaseUom: 85000,
        version: 1,
      },
    ]);
    mockCostApi.standard.mockResolvedValue({
      revisionId: "rev1",
      seriesId: "s1",
      factoryId: "f1",
      legalEntityId: "le1",
      itemId: "i1",
      itemCode: "FG-1",
      itemName: "Widget",
      baseUom: "PCS",
      currency: "IDR",
      revisionNo: 1,
      status: "SUBMITTED",
      kind: "REVISION",
      costingBasis: "MANUFACTURED",
      effectiveFrom: "2026-12-13",
      lotSizeBasis: 100,
      totalPerBaseUom: 85000,
      version: 1,
      elements: [
        {
          id: "e1",
          lineNo: 1,
          costElement: "MATERIAL",
          componentItemId: "rm1",
          componentItemCode: "RM-1",
          componentItemName: "Steel",
          qtyPerBase: 2,
          unitPriceOrRate: 20000,
          priceSource: "LAST_PURCHASE",
          amountPerBaseUom: 40000,
        },
      ],
      history: [{ id: "h1", entityType: "STANDARD_REVISION", entityId: "rev1", fromStatus: "DRAFT", toStatus: "SUBMITTED", at: "2026-12-13T10:00:00Z" }],
    });
    mockCostApi.approveStandard.mockResolvedValue({});
  });

  it("CostRatesPage gates creation and approval buttons by permission", async () => {
    renderPage(<CostRatesPage />, ["COST_VIEW"]);
    expect(await screen.findByText(/LABOR/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /new rate/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /approve/i })).not.toBeInTheDocument();

    renderPage(<CostRatesPage />, ["COST_VIEW", "COST_RATE_MANAGE", "COST_STD_APPROVE"]);
    expect(await screen.findByRole("button", { name: /new rate/i })).toBeInTheDocument();
    expect(await screen.findByRole("button", { name: /approve/i })).toBeInTheDocument();
  });

  it("OverheadPoolsPage displays pools/rules and gates config actions", async () => {
    renderPage(<OverheadPoolsPage />, ["COST_VIEW"]);
    expect(await screen.findByText("UTILITIES")).toBeInTheDocument();
    expect(screen.getByText("LABOR_HOURS")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /new overhead pool/i })).not.toBeInTheDocument();

    renderPage(<OverheadPoolsPage />, ["COST_VIEW", "COST_OVERHEAD_CONFIG"]);
    expect(await screen.findByRole("button", { name: /new overhead pool/i })).toBeInTheDocument();
  });

  it("StandardCostListPage hides Roll up without COST_STD_PREPARE and shows it with permission", async () => {
    renderPage(<StandardCostListPage />, ["COST_VIEW"]);
    expect(await screen.findByText(/FG-1/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /roll up from bom/i })).not.toBeInTheDocument();

    renderPage(<StandardCostListPage />, ["COST_VIEW", "COST_STD_PREPARE"]);
    expect(await screen.findByRole("button", { name: /roll up from bom/i })).toBeInTheDocument();
  });

  it("StandardCostDetailPage approves submitted revision when user holds COST_STD_APPROVE", async () => {
    cleanup();
    setUser("u2", ["COST_VIEW", "COST_STD_APPROVE"]);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter initialEntries={["/costing/standards/rev1"]}>
          <Routes>
            <Route path="/costing/standards/:id" element={<StandardCostDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const approveBtn = await screen.findByRole("button", { name: /^approve$/i });
    await userEvent.click(approveBtn);
    await waitFor(() => expect(mockCostApi.approveStandard).toHaveBeenCalledWith("rev1"));
  });
});
