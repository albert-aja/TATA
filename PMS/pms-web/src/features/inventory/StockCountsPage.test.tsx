import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { useAuthStore } from "../../store/authStore";
import { inventoryApi } from "./api";
import StockCountsPage from "./StockCountsPage";

vi.mock("./api", () => ({
  inventoryApi: {
    stockCounts: vi.fn(),
    stockCount: vi.fn(),
    createStockCount: vi.fn(),
    recordStockCountLines: vi.fn(),
    submitStockCount: vi.fn(),
    approveStockCount: vi.fn(),
    rejectStockCount: vi.fn(),
  },
}));
vi.mock("../org/api", () => ({
  orgApi: {
    warehouses: vi.fn().mockResolvedValue([
      { id: "w1", factoryId: "f1", code: "WH-A", name: "Main WH" },
    ]),
  },
}));

describe("StockCountsPage", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    useAuthStore.setState({
      profile: { id: "u2", fullName: "Approver", permissions: ["INV_VIEW", "INV_COUNT", "INV_COUNT_APPROVE"], grants: [] },
      loaded: true,
    });
  });

  it("renders submitted stock count and supports four-eyes approve", async () => {
    vi.mocked(inventoryApi.stockCounts).mockResolvedValue([
      {
        id: "c1",
        no: "CNT/FAC1/001",
        factoryId: "f1",
        warehouseId: "w1",
        binId: null,
        countType: "CYCLE",
        status: "SUBMITTED",
        reason: "Cycle",
        submittedBy: "u1",
        approvedBy: null,
        createdAt: "2026-12-15T10:00:00Z",
        lineCount: 1,
      },
    ]);
    vi.mocked(inventoryApi.approveStockCount).mockResolvedValue({
      id: "c1",
      no: "CNT/FAC1/001",
      factoryId: "f1",
      warehouseId: "w1",
      binId: null,
      countType: "CYCLE",
      status: "POSTED",
      reason: "Cycle",
      submittedBy: "u1",
      approvedBy: "u2",
      decidedAt: "2026-12-15T10:10:00Z",
      decisionNote: null,
      createdAt: "2026-12-15T10:00:00Z",
      lineCount: 1,
      version: 2,
      lines: [],
      duplicate: false,
    });

    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={qc}>
        <StockCountsPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("CNT/FAC1/001")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Approve" }));
    expect(inventoryApi.approveStockCount).toHaveBeenCalledWith("c1");
  });
});
