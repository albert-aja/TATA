import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { useAuthStore } from "../../store/authStore";
import { approvalPoliciesApi, approvalsApi } from "./api";
import ApprovalsPage from "./ApprovalsPage";

vi.mock("./api", () => ({
  approvalsApi: {
    inbox: vi.fn(),
    list: vi.fn(),
    get: vi.fn(),
    approve: vi.fn(),
    reject: vi.fn(),
    cancel: vi.fn(),
  },
  approvalPoliciesApi: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    activate: vi.fn(),
    retire: vi.fn(),
  },
}));

describe("ApprovalsPage", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    useAuthStore.setState({
      profile: {
        id: "u1",
        fullName: "Approver",
        permissions: ["APPROVAL_VIEW", "APPROVAL_POLICY_MANAGE"],
        orgWidePermissions: ["APPROVAL_VIEW", "APPROVAL_POLICY_MANAGE"],
        grants: [],
      },
      loaded: true,
    });
  });

  it("renders inbox items and approves with confirmation dialog", async () => {
    vi.mocked(approvalsApi.inbox).mockResolvedValue([
      {
        id: "req-1",
        policyId: "pol-1",
        policyVersion: 1,
        docType: "ADJUSTMENT",
        docId: "doc-1",
        docNo: "ADJ/FA/26/12/0001",
        factoryId: "fac-1",
        warehouseId: "wh-1",
        requestedBy: "u-req",
        requestedAt: "2026-12-15T10:00:00Z",
        status: "PENDING",
        currentStepNo: 1,
        activeStepName: "Warehouse Adjustment Approval",
        activeStepMode: "SEQUENTIAL",
        approvalsSoFar: 0,
        minApprovals: 1,
        metrics: { qty_abs: 15 },
        resolutionNote: null,
        resolvedAt: null,
      },
    ]);
    vi.mocked(approvalsApi.approve).mockResolvedValue({
      id: "req-1",
      policyId: "pol-1",
      policyVersion: 1,
      docType: "ADJUSTMENT",
      docId: "doc-1",
      docNo: "ADJ/FA/26/12/0001",
      factoryId: "fac-1",
      warehouseId: "wh-1",
      requestedBy: "u-req",
      requestedAt: "2026-12-15T10:00:00Z",
      status: "APPROVED",
      currentStepNo: 1,
      metrics: { qty_abs: 15 },
      resolutionNote: "Checked",
      resolvedAt: "2026-12-15T10:05:00Z",
      steps: [],
      history: [],
    });

    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={qc}>
        <ApprovalsPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("ADJ/FA/26/12/0001")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Approve" }));
    await userEvent.type(screen.getByLabelText("Note (optional)"), "Checked");
    await userEvent.click(screen.getByRole("button", { name: "Confirm approve" }));

    expect(approvalsApi.approve).toHaveBeenCalledWith("req-1", "Checked");
  });

  it("shows Policies tab for org-wide APPROVAL_POLICY_MANAGE and activates draft policy", async () => {
    vi.mocked(approvalsApi.inbox).mockResolvedValue([]);
    vi.mocked(approvalPoliciesApi.list).mockResolvedValue([
      {
        id: "pol-2",
        docType: "PURCHASE_ORDER",
        name: "High Value PO",
        version: 2,
        status: "DRAFT",
        scopeType: "ORG",
        scopeId: null,
        allowSameApprover: false,
        validFrom: null,
        validTo: null,
        createdAt: "2026-12-15T10:00:00Z",
        updatedAt: "2026-12-15T10:00:00Z",
        steps: [
          {
            stepNo: 1,
            name: "Manager",
            mode: "SEQUENTIAL",
            approverPermission: "PROC_APPROVE",
            approverScopeRule: "DOCUMENT_LOCATION",
            minApprovals: 1,
            condition: null,
          },
        ],
      },
    ]);
    vi.mocked(approvalPoliciesApi.activate).mockResolvedValue({
      id: "pol-2",
      docType: "PURCHASE_ORDER",
      name: "High Value PO",
      version: 2,
      status: "ACTIVE",
      scopeType: "ORG",
      scopeId: null,
      allowSameApprover: false,
      validFrom: null,
      validTo: null,
      createdAt: "2026-12-15T10:00:00Z",
      updatedAt: "2026-12-15T10:00:00Z",
      steps: [],
    });

    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={qc}>
        <ApprovalsPage />
      </QueryClientProvider>,
    );

    await userEvent.click(screen.getByRole("tab", { name: "Policies" }));
    expect(await screen.findByText("High Value PO")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Activate" }));
    expect(approvalPoliciesApi.activate).toHaveBeenCalledWith("pol-2");
  });
});
