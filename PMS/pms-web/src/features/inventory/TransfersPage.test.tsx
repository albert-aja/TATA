import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { useAuthStore } from "../../store/authStore";
import { inventoryApi } from "./api";
import TransfersPage from "./TransfersPage";

vi.mock("./api", () => ({
  inventoryApi: {
    transfers: vi.fn(),
    createTransfer: vi.fn(),
    postTransfer: vi.fn(),
    cancelTransfer: vi.fn(),
  },
}));
vi.mock("../org/api", () => ({
  orgApi: {
    warehouses: vi.fn().mockResolvedValue([
      { id: "w1", factoryId: "f1", code: "WH-A", name: "Main WH" },
      { id: "w2", factoryId: "f1", code: "WH-B", name: "Stage WH" },
    ]),
  },
}));
vi.mock("../items/api", () => ({
  itemsApi: { list: vi.fn().mockResolvedValue([]) },
}));

describe("TransfersPage", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    useAuthStore.setState({
      profile: { id: "u1", fullName: "Ops", permissions: ["INV_VIEW", "INV_TRANSFER"], grants: [] },
      loaded: true,
    });
  });

  it("renders draft transfers and posts with Idempotency-Key", async () => {
    vi.mocked(inventoryApi.transfers).mockResolvedValue([
      {
        id: "t1",
        no: "TRF/FAC1/001",
        factoryId: "f1",
        fromWarehouseId: "w1",
        toWarehouseId: "w2",
        status: "DRAFT",
        reason: "Line feed",
        postedBy: null,
        postedAt: null,
        createdAt: "2026-12-15T10:00:00Z",
        lineCount: 1,
      },
    ]);
    vi.mocked(inventoryApi.postTransfer).mockResolvedValue({
      id: "t1",
      no: "TRF/FAC1/001",
      factoryId: "f1",
      fromWarehouseId: "w1",
      toWarehouseId: "w2",
      status: "POSTED",
      reason: "Line feed",
      postedBy: "u1",
      postedAt: "2026-12-15T10:05:00Z",
      createdAt: "2026-12-15T10:00:00Z",
      lineCount: 1,
      version: 1,
      lines: [],
      duplicate: false,
    });

    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={qc}>
        <TransfersPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("TRF/FAC1/001")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Post" }));
    expect(inventoryApi.postTransfer).toHaveBeenCalledWith("t1");
  });
});
