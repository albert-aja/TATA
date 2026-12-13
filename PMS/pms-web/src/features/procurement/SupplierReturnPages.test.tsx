import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const supplierReturns = vi.fn();
const supplierReturn = vi.fn();
const dispatchSupplierReturn = vi.fn();
const approveSupplierReturn = vi.fn();

vi.mock("./api", () => ({
  procurementApi: {
    supplierReturns: (p: unknown) => supplierReturns(p),
    supplierReturn: (id: string) => supplierReturn(id),
    createSupplierReturn: vi.fn(),
    submitSupplierReturn: vi.fn(),
    approveSupplierReturn: (id: string, note?: string) => approveSupplierReturn(id, note),
    rejectSupplierReturn: vi.fn(),
    cancelSupplierReturn: vi.fn(),
    dispatchSupplierReturn: (id: string, key: string) => dispatchSupplierReturn(id, key),
    closeSupplierReturn: vi.fn(),
    suppliers: vi.fn().mockResolvedValue([]),
  },
}));

vi.mock("../org/api", () => ({ orgApi: { warehouses: vi.fn().mockResolvedValue([]) } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]) } }));

import { useAuthStore } from "../../store/authStore";
import { renderWithProviders } from "../../test/renderWithProviders";
import SupplierReturnDetailPage from "./SupplierReturnDetailPage";
import SupplierReturnListPage from "./SupplierReturnListPage";

describe("Supplier return pages", () => {
  beforeEach(() => {
    supplierReturns.mockReset().mockResolvedValue([
      {
        id: "sr1",
        no: "SRT/F1/12/2026/0001",
        factoryId: "f1",
        warehouseId: "w1",
        supplierId: "s1",
        supplierCode: "ACME",
        ncrId: null,
        status: "APPROVED",
        reasonCode: "DEFECTIVE_LOT",
        lineCount: 1,
        createdAt: "2026-12-13T09:00:00Z",
      },
    ]);
    supplierReturn.mockReset().mockResolvedValue({
      id: "sr1",
      no: "SRT/F1/12/2026/0001",
      factoryId: "f1",
      warehouseId: "w1",
      supplierId: "s1",
      supplierCode: "ACME",
      goodsReceiptId: null,
      poId: null,
      ncrId: null,
      status: "APPROVED",
      reasonCode: "DEFECTIVE_LOT",
      note: "Quarantined batch",
      createdBy: "creator",
      submittedBy: "creator",
      approvedBy: "approver",
      decidedAt: "2026-12-13T09:05:00Z",
      decisionNote: null,
      dispatchedBy: null,
      dispatchedAt: null,
      closedBy: null,
      closedAt: null,
      createdAt: "2026-12-13T09:00:00Z",
      lines: [
        {
          id: "l1",
          lineNo: 1,
          receiptLineId: null,
          itemId: "i1",
          itemCode: "RM-01",
          itemName: "Pipe",
          binId: null,
          lotId: "lot1",
          lotNo: "LOT-RET",
          qty: 4,
          uom: "PCS",
          inventoryClass: "RAW",
          disposition: "RETURN",
          ledgerId: null,
          serials: [],
        },
      ],
    });
    dispatchSupplierReturn.mockReset().mockResolvedValue({});
    approveSupplierReturn.mockReset().mockResolvedValue({});
  });

  it("renders supplier return list and hides creation without PROC_MANAGE", async () => {
    useAuthStore.setState({
      profile: { id: "u1", fullName: "Viewer", permissions: ["PROC_VIEW"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    renderWithProviders(<SupplierReturnListPage />);
    expect(await screen.findByText("SRT/F1/12/2026/0001")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /new supplier return/i })).not.toBeInTheDocument();
  });

  it("dispatches approved supplier return with Idempotency-Key", async () => {
    useAuthStore.setState({
      profile: { id: "u2", fullName: "Receiver", permissions: ["PROC_VIEW", "INV_RECEIVE"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    renderWithProviders(<SupplierReturnDetailPage />, {
      path: "/procurement/supplier-returns/:id",
      url: "/procurement/supplier-returns/sr1",
    });
    expect(await screen.findByText("SRT/F1/12/2026/0001")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: /dispatch return/i }));
    await waitFor(() =>
      expect(dispatchSupplierReturn).toHaveBeenCalledWith("sr1", expect.stringMatching(/^[0-9a-f-]{36}$/)),
    );
  });
});
