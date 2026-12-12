import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const purchaseOrder = vi.fn();
const poSubmit = vi.fn();
const poApprove = vi.fn();
const poReject = vi.fn();
const poCancel = vi.fn();
const poClose = vi.fn();
vi.mock("./api", () => ({
  procurementApi: {
    purchaseOrder: (id: string) => purchaseOrder(id), poSubmit: (id: string) => poSubmit(id), poApprove: (id: string, n?: string) => poApprove(id, n),
    poReject: (id: string, n: string) => poReject(id, n), poCancel: (id: string) => poCancel(id), poClose: (id: string) => poClose(id), updatePo: vi.fn(),
    suppliers: vi.fn().mockResolvedValue([]),
  },
}));
vi.mock("../org/api", () => ({ orgApi: { factories: vi.fn().mockResolvedValue([]) } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import PoDetailPage from "./PoDetailPage";

const po = (over: object = {}) => ({
  id: "p1", no: "PO/F1/12/2026/0001", factoryId: "fa", supplierId: "s1", supplierCode: "ACME", status: "SUBMITTED", currency: "IDR", expectedDate: "2026-12-20",
  note: "rush", createdBy: "creator", submittedBy: "creator", approvedBy: null, decidedAt: null, decisionNote: null, version: 1,
  lines: [{ id: "l1", lineNo: 1, itemId: "i1", itemCode: "STEEL", itemName: "Steel", qty: 10, uom: "KG", receivedQty: 4 }],
  ...over,
});
function as(id: string, permissions: string[]) {
  useAuthStore.setState({ profile: { id, fullName: "A", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<PoDetailPage />, { path: "/procurement/purchase-orders/:id", url: "/procurement/purchase-orders/p1" });

describe("PoDetailPage", () => {
  beforeEach(() => {
    [poSubmit, poApprove, poReject, poCancel, poClose].forEach((m) => m.mockReset().mockResolvedValue(po()));
    purchaseOrder.mockReset().mockResolvedValue(po());
  });

  it("shows header, lines with ordered and received quantities", async () => {
    as("viewer", ["PROC_VIEW"]);
    open();
    expect(await screen.findByText("PO/F1/12/2026/0001")).toBeInTheDocument();
    expect(screen.getByText(/ACME/)).toBeInTheDocument();
    const row = screen.getByText("STEEL").closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("10");
    expect(row).toHaveTextContent("4");
    expect(screen.queryByRole("button", { name: /approve|reject|submit|cancel|close|receive/i })).not.toBeInTheDocument();
  });

  it("lets a different approver approve or reject, never the submitter", async () => {
    as("approver", ["PROC_VIEW", "PROC_APPROVE"]);
    open();
    expect(await screen.findByRole("button", { name: /^approve/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^reject/i })).toBeInTheDocument();
  });

  it("hides Approve and Reject from the submitter", async () => {
    as("creator", ["PROC_VIEW", "PROC_APPROVE", "PROC_MANAGE"]);
    open();
    await screen.findByText("PO/F1/12/2026/0001");
    expect(screen.queryByRole("button", { name: /^approve/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^reject/i })).not.toBeInTheDocument();
  });

  it("approves after confirming", async () => {
    as("approver", ["PROC_VIEW", "PROC_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^approve/i }));
    await userEvent.click(screen.getByRole("button", { name: /confirm approve/i }));
    await waitFor(() => expect(poApprove).toHaveBeenCalledWith("p1", undefined));
  });

  it("requires a note to reject", async () => {
    as("approver", ["PROC_VIEW", "PROC_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^reject/i }));
    await userEvent.click(screen.getByRole("button", { name: /confirm reject/i }));
    expect(await screen.findByText(/note is required/i)).toBeInTheDocument();
    expect(poReject).not.toHaveBeenCalled();
    await userEvent.type(screen.getByLabelText(/note/i), "too expensive");
    await userEvent.click(screen.getByRole("button", { name: /confirm reject/i }));
    await waitFor(() => expect(poReject).toHaveBeenCalledWith("p1", "too expensive"));
  });

  it("keeps the dialog open and shows the server message when the decision fails", async () => {
    poApprove.mockRejectedValue({ response: { status: 422, data: { message: "Supplier ACME is inactive" } } });
    as("approver", ["PROC_VIEW", "PROC_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^approve/i }));
    await userEvent.click(screen.getByRole("button", { name: /confirm approve/i }));
    expect(await screen.findByText(/supplier ACME is inactive/i)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /confirm approve/i })).toBeInTheDocument();
  });

  it("gives the creator Submit, Edit and Cancel on a draft", async () => {
    purchaseOrder.mockResolvedValue(po({ status: "DRAFT", submittedBy: null }));
    as("creator", ["PROC_VIEW", "PROC_MANAGE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /submit for approval/i }));
    await waitFor(() => expect(poSubmit).toHaveBeenCalledWith("p1"));
    expect(screen.getByRole("button", { name: /^edit/i })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /cancel purchase order/i }));
    await waitFor(() => expect(poCancel).toHaveBeenCalledWith("p1"));
  });

  it("does not give another manager Submit, Edit or Cancel", async () => {
    purchaseOrder.mockResolvedValue(po({ status: "DRAFT", submittedBy: null }));
    as("someone", ["PROC_VIEW", "PROC_MANAGE"]);
    open();
    await screen.findByText("PO/F1/12/2026/0001");
    expect(screen.queryByRole("button", { name: /submit for approval|^edit|cancel purchase order/i })).not.toBeInTheDocument();
  });

  it("offers Receive goods on an approved order to people who can receive, and Close on a partial one", async () => {
    purchaseOrder.mockResolvedValue(po({ status: "APPROVED" }));
    as("clerk", ["PROC_VIEW", "INV_RECEIVE"]);
    const { unmount } = open();
    const link = await screen.findByRole("link", { name: /receive goods/i });
    expect(link).toHaveAttribute("href", "/procurement/receipts/new?poId=p1");
    unmount();
    purchaseOrder.mockResolvedValue(po({ status: "PARTIAL" }));
    as("buyer", ["PROC_VIEW", "PROC_MANAGE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /close purchase order/i }));
    await waitFor(() => expect(poClose).toHaveBeenCalledWith("p1"));
  });

  it("explains a 404", async () => {
    purchaseOrder.mockRejectedValue({ response: { status: 404 } });
    as("viewer", ["PROC_VIEW"]);
    open();
    expect(await screen.findByText(/not found or you have no access/i)).toBeInTheDocument();
    void within;
  });
});
