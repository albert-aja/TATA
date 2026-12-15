import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import CostMarginPage from "./CostMarginPage";
import { costingMarginApi } from "./api";
import { setLanguage } from "../../lib/locale";

const mocks = vi.hoisted(() => ({ notify: vi.fn() }));
vi.mock("notistack", () => ({ useSnackbar: () => ({ enqueueSnackbar: mocks.notify }) }));
vi.mock("./api", () => ({
  costingMarginApi: {
    getProfitabilityReport: vi.fn(),
    listMarginRecords: vi.fn(),
    listSnapshots: vi.fn(),
    listAlerts: vi.fn(),
    listOpeningEntries: vi.fn(),
    decideOpeningEntry: vi.fn(),
    listPurchaseReferences: vi.fn(),
    approvePurchaseReference: vi.fn(),
    listThresholdPolicies: vi.fn(),
    approveThresholdPolicy: vi.fn(),
  },
}));

describe("CostMarginPage", () => {
  beforeEach(() => {
    setLanguage("en");
    vi.clearAllMocks();
    vi.mocked(costingMarginApi.getProfitabilityReport).mockResolvedValue({
      viewMode: "AS_ADJUSTED",
      totalUnits: 3,
      knownCostUnits: 2,
      estimatedCostUnits: 1,
      uncostedUnits: 0,
      totalNetRevenueKnown: 4000000,
      totalCostKnown: 3000000,
      totalGrossMarginKnown: 1000000,
      knownMarginPct: 25,
      totalIndicativeMargin: 300000,
    });
    vi.mocked(costingMarginApi.listMarginRecords).mockResolvedValue([
      {
        id: "mr-1",
        stockUnitId: "su-1",
        salesOrderItemId: "soi-1",
        storeId: "st-1",
        storeCode: "JKT-01",
        recordedAt: "2026-12-15T08:00:00Z",
        recognitionEvent: "DELIVERY_DELIVERED",
        costOrigin: "MANUFACTURED",
        costType: "ACTUAL",
        costStatus: "KNOWN",
        estimateBasis: null,
        costSnapshotVersion: 1,
        costAmount: 1500000,
        costCurrency: "IDR",
        grossPrice: 2000000,
        financingComponent: 0,
        netPrice: 2000000,
        priceCurrency: "IDR",
        grossMarginAmount: 500000,
        grossMarginPct: 25,
        markupPct: 33.3333,
        supersedesId: null,
        adjustmentReason: null,
      },
    ]);
    vi.mocked(costingMarginApi.listSnapshots).mockResolvedValue([
      {
        id: "snap-1",
        eventId: "ev-1",
        sourceCostRef: "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
        costVersion: 2,
        costType: "ACTUAL",
        recordKind: "FINAL",
        scope: "LOT",
        legalEntityRef: "LE-01",
        factoryRef: "FAC-1",
        pmsItemCode: "FG-TV-55",
        gtin: null,
        lotNo: "LOT-01",
        serialNo: null,
        baseUom: "EA",
        currency: "IDR",
        costPerBaseUom: 1500000,
        effectiveFrom: null,
        contentHash: "a".repeat(64),
        publishedAt: "2026-12-15T07:00:00Z",
        elements: [],
      },
    ]);
    vi.mocked(costingMarginApi.listAlerts).mockResolvedValue([]);
    vi.mocked(costingMarginApi.listOpeningEntries).mockResolvedValue([]);
    vi.mocked(costingMarginApi.listPurchaseReferences).mockResolvedValue([]);
    vi.mocked(costingMarginApi.listThresholdPolicies).mockResolvedValue([]);
  });

  it("renders profitability KPIs, switches view mode, and shows PMS snapshots", async () => {
    const user = userEvent.setup();
    render(<CostMarginPage />);

    expect(await screen.findByText("JKT-01")).toBeInTheDocument();
    expect(screen.getAllByText("25%").length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText("Known Margin %")).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "As-Recorded" }));
    await waitFor(() => {
      expect(costingMarginApi.getProfitabilityReport).toHaveBeenCalledWith({ viewMode: "AS_RECORDED" });
    });

    await user.click(screen.getByRole("tab", { name: /PMS Cost Snapshots & Alerts/ }));
    expect(await screen.findByText(/FG-TV-55/)).toBeInTheDocument();
  });
});
