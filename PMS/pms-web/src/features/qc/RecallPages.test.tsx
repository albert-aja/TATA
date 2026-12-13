import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const recalls = vi.fn();
const recall = vi.fn();
const traceRecall = vi.fn();
const quarantineRecall = vi.fn();

vi.mock("./api", () => ({
  qcApi: {
    recalls: (p: unknown) => recalls(p),
    recall: (id: string) => recall(id),
    createRecall: vi.fn(),
    addRecallSubject: vi.fn(),
    traceRecall: (id: string) => traceRecall(id),
    quarantineRecall: (id: string, reason?: string) => quarantineRecall(id, reason),
    updateRecallFinding: vi.fn(),
    closeRecall: vi.fn(),
  },
}));

vi.mock("../org/api", () => ({ orgApi: { factories: vi.fn().mockResolvedValue([]) } }));

import { useAuthStore } from "../../store/authStore";
import { renderWithProviders } from "../../test/renderWithProviders";
import RecallDetailPage from "./RecallDetailPage";
import RecallListPage from "./RecallListPage";

describe("Recall pages", () => {
  beforeEach(() => {
    recalls.mockReset().mockResolvedValue([
      {
        id: "rc1",
        no: "RCL/F1/12/2026/0001",
        factoryId: "f1",
        status: "OPEN",
        severity: "CRITICAL",
        reason: "Contaminated resin",
        openedAt: "2026-12-13T09:00:00Z",
        closedAt: null,
        subjectCount: 1,
        findingCount: 2,
      },
    ]);
    recall.mockReset().mockResolvedValue({
      id: "rc1",
      no: "RCL/F1/12/2026/0001",
      factoryId: "f1",
      status: "OPEN",
      severity: "CRITICAL",
      reason: "Contaminated resin",
      scopeDescription: null,
      openedBy: "u1",
      openedAt: "2026-12-13T09:00:00Z",
      closedBy: null,
      closedAt: null,
      closureNote: null,
      subjects: [{ id: "s1", subjectType: "LOT", subjectId: "lot-1", subjectRef: "RM-BAD" }],
      findings: [
        {
          id: "fnd-1",
          factoryId: "f1",
          locationType: "WAREHOUSE",
          locationId: "w1",
          locationRef: "RAW",
          itemId: "i1",
          itemCode: "RM-01",
          itemName: "Resin",
          lotId: "lot-1",
          lotNo: "RM-BAD",
          qty: 10,
          status: "FOUND",
          actionDocType: null,
          actionDocId: null,
          note: null,
          updatedAt: "2026-12-13T09:05:00Z",
        },
      ],
      logs: [{ id: "log-1", at: "2026-12-13T09:00:00Z", actorId: "u1", event: "OPENED", note: "Contaminated resin" }],
    });
    traceRecall.mockReset().mockResolvedValue({});
    quarantineRecall.mockReset().mockResolvedValue({});
  });

  it("renders recall list and hides Open recall without QC_RECALL_MANAGE", async () => {
    useAuthStore.setState({
      profile: { id: "u1", fullName: "Viewer", permissions: ["QC_VIEW"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    renderWithProviders(<RecallListPage />);
    expect(await screen.findByText("RCL/F1/12/2026/0001")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /open recall/i })).not.toBeInTheDocument();
  });

  it("runs trace and quarantine all on RecallDetailPage", async () => {
    useAuthStore.setState({
      profile: { id: "u2", fullName: "Mgr", permissions: ["QC_VIEW", "QC_RECALL_MANAGE"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    renderWithProviders(<RecallDetailPage />, { path: "/quality/recalls/:id", url: "/quality/recalls/rc1" });
    expect(await screen.findByText("LOT: RM-BAD")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: /run trace/i }));
    await waitFor(() => expect(traceRecall).toHaveBeenCalledWith("rc1"));

    await userEvent.click(screen.getByRole("button", { name: /quarantine all/i }));
    await waitFor(() => expect(quarantineRecall).toHaveBeenCalledWith("rc1", undefined));
  });
});
