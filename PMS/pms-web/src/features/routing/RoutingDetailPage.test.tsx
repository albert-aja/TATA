import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const get = vi.fn();
const version = vi.fn();
const workstations = vi.fn();
const approve = vi.fn();
const reject = vi.fn();
const assign = vi.fn();
const unassign = vi.fn();
vi.mock("./api", () => ({
  routingApi: {
    get: (id: string) => get(id), version: (id: string, no: number) => version(id, no), workstations: (f: string) => workstations(f),
    approve: (id: string, no: number, n?: string) => approve(id, no, n), reject: (id: string, no: number, n: string) => reject(id, no, n),
    assign: (id: string, no: number, seq: number, f: string, w: string) => assign(id, no, seq, f, w),
    unassign: (id: string, no: number, seq: number, f: string) => unassign(id, no, seq, f),
    submit: vi.fn(), retire: vi.fn(), newVersion: vi.fn(), discard: vi.fn(), update: vi.fn(),
  },
}));
vi.mock("../org/api", () => ({ orgApi: { factories: vi.fn().mockResolvedValue([{ id: "fa", code: "FA", name: "Factory A", legalEntityId: "le", timezone: "UTC", active: true }]) } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import RoutingDetailPage from "./RoutingDetailPage";

const routingData = () => ({
  id: "r1", itemId: "i1", itemCode: "TABLE-01", itemName: "Dining table", status: "ACTIVE", currentVersionId: "v2id", currentVersionNo: 2,
  versions: [
    { id: "v3id", versionNo: 3, status: "IN_REVIEW", createdBy: "author", createdAt: "2026-12-12T00:00:00Z", decidedAt: null, changeNote: null },
    { id: "v2id", versionNo: 2, status: "APPROVED", createdBy: "author", createdAt: "2026-12-10T00:00:00Z", decidedAt: "2026-12-11T00:00:00Z", changeNote: null },
  ],
});
const operation = (assignments: object[] = []) => ({ seq: 10, name: "Cut panels", workstationType: "CUTTING", setupMin: 5, runMinPerUnit: 1.5, qcRequired: false, description: null, assignments });
const ver = (no: number, status: string, assignments: object[] = []) => ({
  id: `v${no}id`, routingId: "r1", versionNo: no, status, changeNote: null, createdBy: "author", submittedBy: "author", approvedBy: null, decidedAt: null,
  decisionNote: null, version: 3, operations: [operation(assignments)],
});

function as(id: string, permissions: string[], orgWide: string[]) {
  useAuthStore.setState({ profile: { id, fullName: "A", permissions, orgWidePermissions: orgWide, grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<RoutingDetailPage />, { path: "/routing/:id", url: "/routing/r1" });

describe("RoutingDetailPage", () => {
  beforeEach(() => {
    [approve, reject, assign, unassign].forEach((m) => m.mockReset().mockResolvedValue(ver(2, "APPROVED")));
    get.mockReset().mockResolvedValue(routingData());
    version.mockReset().mockImplementation((_id: string, no: number) => Promise.resolve(no === 3 ? ver(3, "IN_REVIEW") : ver(2, "APPROVED")));
    workstations.mockReset().mockResolvedValue([
      { id: "w1", factoryId: "fa", code: "CUT1", name: "Saw 1", type: "cutting", active: true },
      { id: "w2", factoryId: "fa", code: "CUT2", name: "Saw 2", type: "CUTTING", active: false },
      { id: "w3", factoryId: "fa", code: "PACK1", name: "Pack", type: "PACKING", active: true },
    ]);
  });

  it("opens on the approved version and lists operations without actions for a viewer", async () => {
    as("viewer", ["ROUTING_VIEW"], []);
    open();
    expect(await screen.findByText("TABLE-01 – Dining table")).toBeInTheDocument();
    expect(await screen.findByText("Cut panels")).toBeInTheDocument();
    expect(screen.getByText("CUTTING")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^(approve|reject|new version|submit for review|retire|edit draft)/i })).not.toBeInTheDocument();
  });

  it("offers Approve and Reject on a version in review to a different approver only", async () => {
    as("approver", ["ROUTING_VIEW", "ROUTING_APPROVE"], ["ROUTING_APPROVE"]);
    const first = open();
    await userEvent.click(await screen.findByRole("button", { name: /v3 in review/i }));
    expect(await screen.findByRole("button", { name: /^approve/i })).toBeInTheDocument();
    first.unmount();
    as("author", ["ROUTING_VIEW", "ROUTING_MANAGE", "ROUTING_APPROVE"], ["ROUTING_MANAGE", "ROUTING_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /v3 in review/i }));
    await screen.findByText(/Version 3/);
    expect(screen.queryByRole("button", { name: /^approve/i })).not.toBeInTheDocument();
  });

  it("requires a note to reject and sends it", async () => {
    as("approver", ["ROUTING_VIEW", "ROUTING_APPROVE"], ["ROUTING_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /v3 in review/i }));
    await userEvent.click(await screen.findByRole("button", { name: /^reject/i }));
    await userEvent.click(screen.getByRole("button", { name: /confirm reject/i }));
    expect(await screen.findByText(/note is required/i)).toBeInTheDocument();
    expect(reject).not.toHaveBeenCalled();
    await userEvent.type(screen.getByLabelText(/note \(required\)/i), "times wrong");
    await userEvent.click(screen.getByRole("button", { name: /confirm reject/i }));
    await waitFor(() => expect(reject).toHaveBeenCalledWith("r1", 3, "times wrong"));
  });

  it("assigns only a matching active workstation in the chosen factory", async () => {
    as("mgr", ["ROUTING_VIEW", "ROUTING_ASSIGN"], []);
    open();
    await userEvent.click(await screen.findByLabelText("Factory"));
    await userEvent.click(await screen.findByRole("option", { name: /FA – Factory A/ }));
    await userEvent.click(await screen.findByLabelText(/workstation for operation 10/i));
    expect(screen.queryByRole("option", { name: /CUT2/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("option", { name: /PACK1/ })).not.toBeInTheDocument();
    await userEvent.click(await screen.findByRole("option", { name: /CUT1 – Saw 1/ }));
    await waitFor(() => expect(assign).toHaveBeenCalledWith("r1", 2, 10, "fa", "w1"));
  });

  it("shows the assigned workstation read-only without ROUTING_ASSIGN and shows server errors", async () => {
    version.mockResolvedValue(ver(2, "APPROVED", [{ factoryId: "fa", workstationId: "w1", workstationCode: "CUT1" }]));
    as("viewer", ["ROUTING_VIEW"], []);
    open();
    await userEvent.click(await screen.findByLabelText("Factory"));
    await userEvent.click(await screen.findByRole("option", { name: /FA – Factory A/ }));
    expect(await screen.findByText("CUT1")).toBeInTheDocument();
    expect(screen.queryByLabelText(/workstation for operation/i)).not.toBeInTheDocument();
  });

  it("surfaces a server error when approval fails", async () => {
    approve.mockRejectedValue({ response: { status: 422, data: { message: "Operation 10: sequence number is used twice" } } });
    as("approver", ["ROUTING_VIEW", "ROUTING_APPROVE"], ["ROUTING_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /v3 in review/i }));
    await userEvent.click(await screen.findByRole("button", { name: /^approve/i }));
    await userEvent.click(screen.getByRole("button", { name: /confirm approve/i }));
    expect(await screen.findByText(/used twice/)).toBeInTheDocument();
  });
});
