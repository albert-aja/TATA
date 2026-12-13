import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { useAuthStore } from "../../store/authStore";
import ProductionCostDetailPage from "./ProductionCostDetailPage";
import ProductionCostListPage from "./ProductionCostListPage";
import VarianceAnalyticsPage from "./VarianceAnalyticsPage";

const mockCostApi = vi.hoisted(() => ({
  productionCosts: vi.fn(),
  productionCost: vi.fn(),
  waiveCompleteness: vi.fn(),
  finalizeProductionCost: vi.fn(),
  adjustments: vi.fn(),
  variances: vi.fn(),
}));

vi.mock("./api", () => ({ costApi: mockCostApi }));
vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([{ id: "f1", code: "FA", name: "Factory A" }]),
  },
}));
vi.mock("../wo/api", () => ({
  woApi: {
    list: vi.fn().mockResolvedValue([{ id: "wo1", no: "WO-1", itemCode: "FG-1", status: "COMPLETED" }]),
  },
}));

function setUser(id: string, permissions: string[]) {
  useAuthStore.getState().setProfile({
    id,
    fullName: "Cost Operator",
    email: "cost@pms.local",
    permissions,
    orgWidePermissions: [],
    grants: [],
  });
  useAuthStore.getState().setLoaded(true);
}

describe("Phase 4e Production Cost & Variance Pages", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    cleanup();
    mockCostApi.productionCosts.mockResolvedValue([
      {
        id: "pc1",
        woId: "wo1",
        woNo: "WO-1",
        factoryId: "f1",
        legalEntityId: "le1",
        itemId: "i1",
        itemCode: "FG-1",
        itemName: "Widget",
        scope: "UNIT",
        qtyGood: 2,
        baseUom: "PCS",
        currency: "IDR",
        costVersion: 1,
        status: "PROVISIONAL",
        totalAmount: 98000,
        costPerBaseUom: 49000,
      },
    ]);
    mockCostApi.productionCost.mockResolvedValue({
      id: "pc1",
      woId: "wo1",
      woNo: "WO-1",
      factoryId: "f1",
      legalEntityId: "le1",
      itemId: "i1",
      itemCode: "FG-1",
      itemName: "Widget",
      scope: "UNIT",
      qtyGood: 2,
      baseUom: "PCS",
      currency: "IDR",
      costVersion: 1,
      status: "PROVISIONAL",
      totalAmount: 98000,
      costPerBaseUom: 49000,
      elements: [
        { id: "el1", costElement: "MATERIAL", amountTotal: 48000, amountPerBaseUom: 24000 },
        { id: "el2", costElement: "LABOR", amountTotal: 50000, amountPerBaseUom: 25000 },
      ],
      units: [
        { id: "un1", serialNo: "SN-001", unitCost: 49000 },
        { id: "un2", serialNo: "SN-002", unitCost: 49000 },
      ],
      completeness: [
        { id: "c1", component: "MATERIAL_RECONCILED", state: "COMPLETE", checkedAt: "2026-12-13T10:00:00Z" },
        { id: "c2", component: "MACHINE_POSTED", state: "PENDING", checkedAt: "2026-12-13T10:00:00Z" },
      ],
      variances: [],
    });
    mockCostApi.adjustments.mockResolvedValue([]);
    mockCostApi.finalizeProductionCost.mockResolvedValue({});
    mockCostApi.variances.mockResolvedValue({
      totalStandardAmount: 90000,
      totalActualAmount: 98000,
      totalVarianceAmount: 8000,
      rows: [
        {
          id: "v1",
          productionCostId: "pc1",
          standardRevisionId: "rev1",
          costElement: "MATERIAL",
          varianceType: "MATERIAL_PRICE",
          standardAmount: 40000,
          actualAmount: 48000,
          varianceAmount: 8000,
          favourable: false,
        },
      ],
    });
  });

  it("ProductionCostListPage gates Compute WO cost button", async () => {
    setUser("u1", ["COST_VIEW"]);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter><ProductionCostListPage /></MemoryRouter>
      </QueryClientProvider>,
    );
    expect(await screen.findByText("WO-1")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /compute wo cost/i })).not.toBeInTheDocument();

    cleanup();
    setUser("u1", ["COST_VIEW", "COST_ACTUAL_FINALIZE"]);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter><ProductionCostListPage /></MemoryRouter>
      </QueryClientProvider>,
    );
    expect(await screen.findByRole("button", { name: /compute wo cost/i })).toBeInTheDocument();
  });

  it("ProductionCostDetailPage displays units, completeness Waive (COST_OVERRIDE), and Finalize (COST_ACTUAL_FINALIZE)", async () => {
    setUser("u2", ["COST_VIEW", "COST_OVERRIDE", "COST_ACTUAL_FINALIZE"]);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter initialEntries={["/costing/production/pc1"]}>
          <Routes>
            <Route path="/costing/production/:id" element={<ProductionCostDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    expect(await screen.findByText("SN-001")).toBeInTheDocument();
    expect(screen.getByText("MACHINE_POSTED")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^waive$/i })).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: /finalize cost/i }));
    await waitFor(() => expect(mockCostApi.finalizeProductionCost).toHaveBeenCalledWith("pc1"));
  });

  it("VarianceAnalyticsPage renders summary totals and variance rows", async () => {
    setUser("u3", ["COST_ANALYZE"]);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter><VarianceAnalyticsPage /></MemoryRouter>
      </QueryClientProvider>,
    );

    expect(await screen.findByText("MATERIAL_PRICE")).toBeInTheDocument();
    expect(screen.getByText("Unfavourable")).toBeInTheDocument();
  });
});
