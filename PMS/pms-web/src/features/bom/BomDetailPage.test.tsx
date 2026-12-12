import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const get = vi.fn();
const version = vi.fn();
const diff = vi.fn();
const submit = vi.fn();
const approve = vi.fn();
const reject = vi.fn();
const retire = vi.fn();
const newVersion = vi.fn();
vi.mock("./api", () => ({
  bomApi: {
    get: (id: string) => get(id), version: (id: string, no: number) => version(id, no), diff: (id: string, f: number, t: number) => diff(id, f, t),
    submit: (id: string, no: number) => submit(id, no), approve: (id: string, no: number, n?: string) => approve(id, no, n),
    reject: (id: string, no: number, n: string) => reject(id, no, n), retire: (id: string, no: number, n?: string) => retire(id, no, n),
    newVersion: (id: string) => newVersion(id), discard: vi.fn(), update: vi.fn(),
  },
}));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]), uoms: vi.fn().mockResolvedValue([]) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import BomDetailPage from "./BomDetailPage";

const bomData = (over: object = {}) => ({
  id: "b1", itemId: "i1", itemCode: "TABLE-01", itemName: "Dining table", status: "ACTIVE", currentVersionId: "v2id", currentVersionNo: 2,
  versions: [
    { id: "v3id", versionNo: 3, status: "IN_REVIEW", createdBy: "author", createdAt: "2026-12-12T00:00:00Z", decidedAt: null, changeNote: null },
    { id: "v2id", versionNo: 2, status: "APPROVED", createdBy: "author", createdAt: "2026-12-10T00:00:00Z", decidedAt: "2026-12-11T00:00:00Z", changeNote: null },
  ], ...over,
});
const line = (qty: number, code = "SCREW") => ({ lineNo: 1, componentItemId: code, componentCode: code, componentName: code + " name", qtyPerBase: qty, uom: "PCS", scrapPct: 0, issueMethod: "MANUAL", optional: false, note: null });
const ver = (no: number, status: string, over: object = {}) => ({
  id: `v${no}id`, bomId: "b1", versionNo: no, status, baseQty: 1, baseUom: "PCS", yieldPct: 100, changeNote: null, createdBy: "author", submittedBy: "author",
  approvedBy: null, decidedAt: null, decisionNote: null, version: 3, lines: [line(4)], ...over,
});

function as(id: string, permissions: string[], orgWide: string[]) {
  useAuthStore.setState({ profile: { id, fullName: "A", permissions, orgWidePermissions: orgWide, grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<BomDetailPage />, { path: "/bom/:id", url: "/bom/b1" });

describe("BomDetailPage", () => {
  beforeEach(() => {
    [submit, approve, reject, retire, newVersion].forEach((m) => m.mockReset().mockResolvedValue(ver(3, "IN_REVIEW")));
    get.mockReset().mockResolvedValue(bomData());
    version.mockReset().mockImplementation((_id: string, no: number) => Promise.resolve(no === 3 ? ver(3, "IN_REVIEW") : ver(2, "APPROVED", { submittedBy: "author", approvedBy: "approver" })));
    diff.mockReset().mockResolvedValue({ fromVersionNo: 2, toVersionNo: 3, headerChanged: false, added: [line(1, "GLUE")], removed: [], changed: [{ componentItemId: "SCREW", componentCode: "SCREW", before: line(4), after: line(6) }] });
  });

  it("opens on the approved version and lists its lines", async () => {
    as("viewer", ["BOM_VIEW"], []);
    open();
    expect(await screen.findByText("TABLE-01 – Dining table")).toBeInTheDocument();
    expect(await screen.findByText(/SCREW – SCREW name/)).toBeInTheDocument();
    expect(screen.getByText(/Version 2: makes 1 PCS/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^(approve|reject|new version|submit for review|retire|edit draft)/i })).not.toBeInTheDocument();
  });

  it("offers Approve and Reject on a version in review to a different approver", async () => {
    as("approver", ["BOM_VIEW", "BOM_APPROVE"], ["BOM_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /v3 in review/i }));
    expect(await screen.findByRole("button", { name: /^approve/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^reject/i })).toBeInTheDocument();
  });

  it("hides Approve and Reject from the person who submitted the version", async () => {
    as("author", ["BOM_VIEW", "BOM_MANAGE", "BOM_APPROVE"], ["BOM_MANAGE", "BOM_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /v3 in review/i }));
    await screen.findByText(/Version 3:/);
    expect(screen.queryByRole("button", { name: /^approve/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^reject/i })).not.toBeInTheDocument();
  });

  it("requires a note to reject and sends it", async () => {
    as("approver", ["BOM_VIEW", "BOM_APPROVE"], ["BOM_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /v3 in review/i }));
    await userEvent.click(await screen.findByRole("button", { name: /^reject/i }));
    await userEvent.click(screen.getByRole("button", { name: /confirm reject/i }));
    expect(await screen.findByText(/note is required/i)).toBeInTheDocument();
    expect(reject).not.toHaveBeenCalled();
    await userEvent.type(screen.getByLabelText(/note \(required\)/i), "qty wrong");
    await userEvent.click(screen.getByRole("button", { name: /confirm reject/i }));
    await waitFor(() => expect(reject).toHaveBeenCalledWith("b1", 3, "qty wrong"));
  });

  it("approves and shows a server error without closing the page", async () => {
    approve.mockRejectedValue({ response: { status: 422, data: { message: "Cycle: A contains B" } } });
    as("approver", ["BOM_VIEW", "BOM_APPROVE"], ["BOM_APPROVE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /v3 in review/i }));
    await userEvent.click(await screen.findByRole("button", { name: /^approve/i }));
    await userEvent.click(screen.getByRole("button", { name: /confirm approve/i }));
    expect(await screen.findByText(/Cycle: A contains B/)).toBeInTheDocument();
    expect(approve).toHaveBeenCalledWith("b1", 3, undefined);
  });

  it("shows New version only when nothing is open, and Retire on the approved version", async () => {
    get.mockResolvedValue(bomData({ versions: [{ id: "v2id", versionNo: 2, status: "APPROVED", createdBy: "author", createdAt: "2026-12-10T00:00:00Z", decidedAt: null, changeNote: null }] }));
    as("author", ["BOM_VIEW", "BOM_MANAGE", "BOM_APPROVE"], ["BOM_MANAGE", "BOM_APPROVE"]);
    open();
    expect(await screen.findByRole("button", { name: /new version/i })).toBeInTheDocument();
    expect(await screen.findByRole("button", { name: /^retire/i })).toBeInTheDocument();
  });

  it("compares two versions and lists added and changed lines", async () => {
    as("viewer", ["BOM_VIEW"], []);
    open();
    await screen.findByText(/Version 2:/);
    await userEvent.click(screen.getByLabelText(/compare with version/i));
    await userEvent.click(await screen.findByRole("option", { name: "Version 3" }));
    const panel = await screen.findByLabelText("Version differences");
    expect(panel).toHaveTextContent(/Added GLUE/);
    expect(panel).toHaveTextContent(/Changed SCREW: 4 PCS, scrap 0% → 6 PCS, scrap 0%/);
    expect(diff).toHaveBeenCalledWith("b1", 3, 2);
  });
});
