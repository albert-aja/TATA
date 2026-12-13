import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const ncrs = vi.fn();
const ncr = vi.fn();
const submitNcr = vi.fn();
const approveNcr = vi.fn();
const startRework = vi.fn();

vi.mock("./api", () => ({
  qcApi: {
    ncrs: (p: unknown) => ncrs(p),
    ncr: (id: string) => ncr(id),
    createNcr: vi.fn(),
    submitNcr: (id: string) => submitNcr(id),
    approveNcr: (id: string, note?: string) => approveNcr(id, note),
    rejectNcr: vi.fn(),
    closeNcr: vi.fn(),
    cancelNcr: vi.fn(),
    uploadNcrAttachment: vi.fn(),
    startRework: (id: string) => startRework(id),
    completeRework: vi.fn(),
  },
}));

vi.mock("../org/api", () => ({ orgApi: { factories: vi.fn().mockResolvedValue([]) } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]) } }));

import { useAuthStore } from "../../store/authStore";
import { renderWithProviders } from "../../test/renderWithProviders";
import NcrDetailPage from "./NcrDetailPage";
import NcrListPage from "./NcrListPage";

describe("NCR pages", () => {
  beforeEach(() => {
    ncrs.mockReset().mockResolvedValue([
      {
        id: "n1",
        no: "NCR/F1/12/2026/0001",
        factoryId: "f1",
        inspectionId: null,
        itemId: "i1",
        itemCode: "RM-01",
        itemName: "Steel",
        lotId: "l1",
        lotNo: "LOT-1",
        qty: 5,
        uom: "PCS",
        title: "Surface burr",
        disposition: "REWORK",
        status: "OPEN",
        createdAt: "2026-12-13T09:00:00Z",
      },
    ]);
    ncr.mockReset().mockResolvedValue({
      id: "n1",
      no: "NCR/F1/12/2026/0001",
      factoryId: "f1",
      inspectionId: null,
      itemId: "i1",
      itemCode: "RM-01",
      itemName: "Steel",
      lotId: "l1",
      lotNo: "LOT-1",
      lotStatus: "QUARANTINE",
      qty: 5,
      uom: "PCS",
      title: "Surface burr",
      description: null,
      disposition: "REWORK",
      status: "SUBMITTED",
      createdBy: "creator",
      submittedBy: "creator",
      submittedAt: "2026-12-13T09:01:00Z",
      approvedBy: null,
      decidedAt: null,
      decisionNote: null,
      closedBy: null,
      closedAt: null,
      closureNote: null,
      createdAt: "2026-12-13T09:00:00Z",
      reworks: [
        {
          id: "rw1",
          no: "RWK/F1/12/2026/0001",
          ncrId: "n1",
          ncrNo: "NCR/F1/12/2026/0001",
          factoryId: "f1",
          woId: null,
          itemId: "i1",
          itemCode: "RM-01",
          itemName: "Steel",
          lotId: "l1",
          lotNo: "LOT-1",
          qty: 5,
          uom: "PCS",
          instructions: "Deburr",
          status: "OPEN",
          startedAt: null,
          completedAt: null,
          completionNote: null,
          createdAt: "2026-12-13T09:02:00Z",
        },
      ],
      attachments: [],
    });
    submitNcr.mockReset().mockResolvedValue({});
    approveNcr.mockReset().mockResolvedValue({});
    startRework.mockReset().mockResolvedValue({});
  });

  it("renders NCR list and hides New NCR without QC_NCR_MANAGE", async () => {
    useAuthStore.setState({
      profile: { id: "u1", fullName: "Viewer", permissions: ["QC_VIEW"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    renderWithProviders(<NcrListPage />);
    expect(await screen.findByText("NCR/F1/12/2026/0001")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /new ncr/i })).not.toBeInTheDocument();
  });

  it("enforces four-eyes on approve button and allows peer approval + starting rework", async () => {
    useAuthStore.setState({
      profile: { id: "creator", fullName: "Creator", permissions: ["QC_VIEW", "QC_NCR_MANAGE", "QC_NCR_APPROVE"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    const { unmount } = renderWithProviders(<NcrDetailPage />, { path: "/quality/ncr/:id", url: "/quality/ncr/n1" });
    expect(await screen.findByText(/NCR\/F1\/12\/2026\/0001/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^approve$/i })).not.toBeInTheDocument();
    unmount();

    useAuthStore.setState({
      profile: { id: "approver", fullName: "Approver", permissions: ["QC_VIEW", "QC_NCR_MANAGE", "QC_NCR_APPROVE"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    renderWithProviders(<NcrDetailPage />, { path: "/quality/ncr/:id", url: "/quality/ncr/n1" });
    await userEvent.click(await screen.findByRole("button", { name: /^approve$/i }));
    await waitFor(() => expect(approveNcr).toHaveBeenCalledWith("n1", undefined));

    await userEvent.click(screen.getByRole("button", { name: /start rework/i }));
    await waitFor(() => expect(startRework).toHaveBeenCalledWith("rw1"));
  });
});
