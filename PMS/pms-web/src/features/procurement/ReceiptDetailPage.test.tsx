import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const receipt = vi.fn();
const postReceipt = vi.fn();
const cancelReceipt = vi.fn();
vi.mock("./api", () => ({
  procurementApi: {
    receipt: (id: string) => receipt(id), postReceipt: (id: string, key: string) => postReceipt(id, key), cancelReceipt: (id: string) => cancelReceipt(id),
    updateReceipt: vi.fn(), purchaseOrder: vi.fn(), suppliers: vi.fn().mockResolvedValue([]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import ReceiptDetailPage from "./ReceiptDetailPage";

const rec = (over: object = {}) => ({
  id: "r1", no: "GRN/F1/12/2026/0001", factoryId: "fa", warehouseId: "wa", poId: "p1", poNo: "PO/F1/12/2026/0001", supplierId: "s1", supplierCode: "ACME", status: "DRAFT",
  deliveryNoteNo: "DN-1", createdBy: "creator", postedBy: null, postedAt: null, version: 0,
  lines: [{ lineNo: 1, poLineId: "l1", itemId: "i1", itemCode: "STEEL", binId: null, lotNo: "L-1", manufacturedAt: null, expiresAt: null, qty: 6, uom: "KG", inventoryClass: "RAW", serials: [] }],
  ...over,
});
function as(id: string, permissions: string[]) {
  useAuthStore.setState({ profile: { id, fullName: "A", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<ReceiptDetailPage />, { path: "/procurement/receipts/:id", url: "/procurement/receipts/r1" });

describe("ReceiptDetailPage", () => {
  beforeEach(() => {
    receipt.mockReset().mockResolvedValue(rec());
    postReceipt.mockReset().mockResolvedValue(rec({ status: "POSTED" }));
    cancelReceipt.mockReset().mockResolvedValue(rec({ status: "CANCELLED" }));
  });

  it("shows the receipt, its purchase order and lines", async () => {
    as("viewer", ["PROC_VIEW"]);
    open();
    expect(await screen.findByText("GRN/F1/12/2026/0001")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "PO/F1/12/2026/0001" })).toHaveAttribute("href", "/procurement/purchase-orders/p1");
    const row = screen.getByText("STEEL").closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("L-1");
    expect(row).toHaveTextContent("6");
    expect(screen.queryByRole("button", { name: /post|cancel|edit/i })).not.toBeInTheDocument();
  });

  it("lets the creator post a draft, sending an idempotency key", async () => {
    as("creator", ["PROC_VIEW", "INV_RECEIVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /post receipt/i }));
    await waitFor(() => expect(postReceipt).toHaveBeenCalledWith("r1", expect.stringMatching(/^[0-9a-f-]{36}$/)));
  });

  it("retries a failed post with the same key but uses a new key after success", async () => {
    postReceipt.mockRejectedValueOnce({ response: { status: 500 } }).mockResolvedValue(rec({ status: "POSTED" }));
    as("creator", ["PROC_VIEW", "INV_RECEIVE"]);
    open();
    const btn = await screen.findByRole("button", { name: /post receipt/i });
    await userEvent.click(btn);
    await waitFor(() => expect(postReceipt).toHaveBeenCalledTimes(1));
    await userEvent.click(await screen.findByRole("button", { name: /post receipt/i }));
    await waitFor(() => expect(postReceipt).toHaveBeenCalledTimes(2));
    expect(postReceipt.mock.calls[1][1]).toBe(postReceipt.mock.calls[0][1]);
  });

  it("keeps the page and shows the line-prefixed message when posting is refused", async () => {
    postReceipt.mockRejectedValue({ response: { status: 422, data: { message: "Line 2: Serial number SN-1 already exists for MOTOR" } } });
    as("creator", ["PROC_VIEW", "INV_RECEIVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /post receipt/i }));
    expect(await screen.findByText(/line 2: serial number SN-1 already exists/i)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /post receipt/i })).toBeInTheDocument();
  });

  it("gives only the creator Edit and Cancel on a draft", async () => {
    as("someone", ["PROC_VIEW", "INV_RECEIVE"]);
    open();
    await screen.findByText("GRN/F1/12/2026/0001");
    expect(screen.queryByRole("link", { name: /^edit/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /cancel receipt/i })).not.toBeInTheDocument();
  });

  it("cancels a draft", async () => {
    as("creator", ["PROC_VIEW", "INV_RECEIVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /cancel receipt/i }));
    await waitFor(() => expect(cancelReceipt).toHaveBeenCalledWith("r1"));
    expect(screen.getByRole("link", { name: /^edit/i })).toHaveAttribute("href", "/procurement/receipts/r1/edit");
  });

  it("shows a posted receipt read-only with who posted it, qcStatus chip, and a link to the ledger", async () => {
    receipt.mockResolvedValue(rec({
      status: "POSTED",
      postedBy: "creator",
      postedAt: "2026-12-12T09:00:00Z",
      lines: [{ lineNo: 1, poLineId: "l1", itemId: "i1", itemCode: "STEEL", binId: null, lotNo: "L-1", manufacturedAt: null, expiresAt: null, qty: 6, uom: "KG", inventoryClass: "RAW", serials: [], qcStatus: "PENDING" }],
    }));
    as("creator", ["PROC_VIEW", "INV_RECEIVE", "INV_VIEW"]);
    open();
    expect(await screen.findByText(/posted/i)).toBeInTheDocument();
    expect(screen.getByText("Pending")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /post receipt|cancel receipt/i })).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: /stock ledger/i })).toHaveAttribute("href", "/warehouse/ledger");
  });

  it("explains a 404", async () => {
    receipt.mockRejectedValue({ response: { status: 404 } });
    as("viewer", ["PROC_VIEW"]);
    open();
    expect(await screen.findByText(/not found or you have no access/i)).toBeInTheDocument();
  });
});
