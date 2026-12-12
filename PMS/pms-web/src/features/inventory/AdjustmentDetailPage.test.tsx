import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const adjustment = vi.fn();
const submit = vi.fn();
const approve = vi.fn();
const reject = vi.fn();
const cancel = vi.fn();
vi.mock("./api", () => ({
  inventoryApi: {
    adjustment: (id: string) => adjustment(id), submit: (id: string) => submit(id), approve: (id: string, n?: string) => approve(id, n),
    reject: (id: string, n: string) => reject(id, n), cancel: (id: string) => cancel(id), updateAdjustment: vi.fn(),
  },
}));
vi.mock("../org/api", () => ({ orgApi: { warehouses: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]), bins: vi.fn().mockResolvedValue([]) } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import AdjustmentDetailPage from "./AdjustmentDetailPage";

const adj = (over: object = {}) => ({
  id: "a1", no: "ADJ/F1/12/2026/0001", factoryId: "fa", warehouseId: "wa", reason: "count correction", status: "SUBMITTED", createdBy: "creator", submittedBy: "creator",
  approvedBy: null, decidedAt: null, decisionNote: null, version: 2,
  lines: [{ lineNo: 1, itemId: "i1", itemCode: "BOLT", binId: null, lotNo: "LOT-1", lotId: null, manufacturedAt: null, expiresAt: null, qtyDelta: 5, uom: "PCS", inventoryClass: "RAW", serials: ["SN-1"] }],
  ...over,
});

function as(id: string, permissions: string[]) {
  useAuthStore.setState({ profile: { id, fullName: "A", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<AdjustmentDetailPage />, { path: "/warehouse/adjustments/:id", url: "/warehouse/adjustments/a1" });

describe("AdjustmentDetailPage", () => {
  beforeEach(() => {
    [submit, approve, reject, cancel].forEach((m) => m.mockReset().mockResolvedValue(adj()));
    adjustment.mockReset().mockResolvedValue(adj());
  });

  it("shows the number, reason, status and lines with lot and serials", async () => {
    as("viewer", ["INV_VIEW"]);
    open();
    expect(await screen.findByText("ADJ/F1/12/2026/0001")).toBeInTheDocument();
    expect(screen.getByText(/count correction/)).toBeInTheDocument();
    expect(screen.getByText(/submitted/i)).toBeInTheDocument();
    const row = screen.getByText("BOLT").closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("LOT-1");
    expect(row).toHaveTextContent("SN-1");
    expect(row).toHaveTextContent("+5");
  });

  it("lets a different approver approve or reject but never the submitter", async () => {
    as("approver", ["INV_VIEW", "INV_ADJUST_APPROVE"]);
    open();
    expect(await screen.findByRole("button", { name: /^approve/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^reject/i })).toBeInTheDocument();
  });

  it("hides Approve and Reject from the person who submitted it", async () => {
    as("creator", ["INV_VIEW", "INV_ADJUST", "INV_ADJUST_APPROVE"]);
    open();
    await screen.findByText("ADJ/F1/12/2026/0001");
    expect(screen.queryByRole("button", { name: /^approve/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^reject/i })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: /cancel adjustment/i })).toBeInTheDocument();
  });

  it("approves with a note", async () => {
    as("approver", ["INV_VIEW", "INV_ADJUST_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^approve/i }));
    await userEvent.type(screen.getByLabelText(/note/i), "checked on site");
    await userEvent.click(screen.getByRole("button", { name: /confirm approve/i }));
    await waitFor(() => expect(approve).toHaveBeenCalledWith("a1", "checked on site"));
  });

  it("requires a note to reject", async () => {
    as("approver", ["INV_VIEW", "INV_ADJUST_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^reject/i }));
    await userEvent.click(screen.getByRole("button", { name: /confirm reject/i }));
    expect(await screen.findByText(/note is required/i)).toBeInTheDocument();
    expect(reject).not.toHaveBeenCalled();
    await userEvent.type(screen.getByLabelText(/note/i), "wrong count");
    await userEvent.click(screen.getByRole("button", { name: /confirm reject/i }));
    await waitFor(() => expect(reject).toHaveBeenCalledWith("a1", "wrong count"));
  });

  it("shows the server's explanation when approval fails and keeps the status", async () => {
    approve.mockRejectedValue({ response: { status: 422, data: { message: "Line 2: Insufficient stock for BOLT in this location" } } });
    as("approver", ["INV_VIEW", "INV_ADJUST_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^approve/i }));
    await userEvent.click(screen.getByRole("button", { name: /confirm approve/i }));
    expect(await screen.findByText(/Insufficient stock for BOLT/)).toBeInTheDocument();
    expect(screen.getByText(/submitted/i)).toBeInTheDocument();
  });

  it("lets the creator submit, edit and cancel a draft, but nobody else", async () => {
    adjustment.mockResolvedValue(adj({ status: "DRAFT", submittedBy: null }));
    as("creator", ["INV_VIEW", "INV_ADJUST"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /^submit/i }));
    await waitFor(() => expect(submit).toHaveBeenCalledWith("a1"));
    expect(screen.getByRole("button", { name: /^edit/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /cancel adjustment/i })).toBeInTheDocument();
  });

  it("offers nothing to another INV_ADJUST holder on someone else's draft", async () => {
    adjustment.mockResolvedValue(adj({ status: "DRAFT", submittedBy: null }));
    as("someone-else", ["INV_VIEW", "INV_ADJUST"]);
    open();
    await screen.findByText("ADJ/F1/12/2026/0001");
    expect(screen.queryByRole("button", { name: /^submit/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^edit/i })).not.toBeInTheDocument();
  });

  it("shows no actions once the adjustment is posted and displays the decision", async () => {
    adjustment.mockResolvedValue(adj({ status: "POSTED", approvedBy: "approver", decisionNote: "checked", decidedAt: "2026-12-11T09:00:00Z" }));
    as("approver", ["INV_VIEW", "INV_ADJUST", "INV_ADJUST_APPROVE"]);
    open();
    expect(await screen.findByText(/checked/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^approve/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /cancel adjustment/i })).not.toBeInTheDocument();
  });

  it("explains a 404 as not found or no access", async () => {
    adjustment.mockRejectedValue({ response: { status: 404 } });
    as("viewer", ["INV_VIEW"]);
    open();
    expect(await screen.findByText(/not found or you have no access/i)).toBeInTheDocument();
  });
});
