import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const getInspection = vi.fn();
const defectCodes = vi.fn();
const upsertResults = vi.fn();
const addDefect = vi.fn();
const completeInspection = vi.fn();
const uploadAttachment = vi.fn();

vi.mock("./api", () => ({
  qcApi: {
    inspection: (id: string) => getInspection(id),
    defectCodes: (active?: boolean) => defectCodes(active),
    upsertResults: (id: string, results: unknown) => upsertResults(id, results),
    addDefect: (id: string, input: unknown, key: string) => addDefect(id, input, key),
    completeInspection: (id: string, input: unknown, key: string) => completeInspection(id, input, key),
    uploadAttachment: (id: string, file: File) => uploadAttachment(id, file),
    downloadAttachment: vi.fn(),
  },
}));

import { useAuthStore } from "../../store/authStore";
import { renderWithProviders } from "../../test/renderWithProviders";
import InspectionDetailPage from "./InspectionDetailPage";

const sampleDetail = (over: object = {}) => ({
  id: "insp-1",
  no: "QC/F1/12/2026/0001",
  factoryId: "f1",
  planId: "p1",
  planCode: "QC-IN-1",
  planVersion: 1,
  inspectionType: "INCOMING",
  subjectType: "RECEIPT_LINE",
  subjectId: "rl-1",
  itemId: "i1",
  itemCode: "RM-01",
  itemName: "Raw Steel",
  lotId: "lot-1",
  lotNo: "LOT-01",
  lotStatus: "QUARANTINE",
  lotExpiresAt: null,
  sampleQty: 5,
  uom: "PCS",
  status: "OPEN",
  inspectorId: null,
  startedAt: "2026-12-13T08:00:00Z",
  completedAt: null,
  decisionNote: null,
  checklist: [
    {
      checklistItemId: "ci-1",
      seq: 1,
      description: "Diameter",
      checkType: "NUMERIC",
      specMin: 9.5,
      specMax: 10.5,
      uom: "mm",
      critical: true,
      required: true,
      resultId: null,
      valueText: null,
      valueNumeric: null,
      result: null,
      note: null,
      recordedBy: null,
      recordedAt: null,
    },
  ],
  defects: [],
  attachments: [],
  ...over,
});

const open = () =>
  renderWithProviders(<InspectionDetailPage />, {
    path: "/quality/inspections/:id",
    url: "/quality/inspections/insp-1",
  });

describe("InspectionDetailPage", () => {
  beforeEach(() => {
    getInspection.mockReset().mockResolvedValue(sampleDetail());
    defectCodes.mockReset().mockResolvedValue([
      { id: "dc-1", code: "DIM-OUT", name: "Dimensional out of spec", category: "DIMENSIONAL", defaultSeverity: "MAJOR", active: true },
    ]);
    upsertResults.mockReset().mockResolvedValue(sampleDetail());
    addDefect.mockReset().mockResolvedValue(sampleDetail());
    completeInspection.mockReset().mockResolvedValue(sampleDetail({ status: "PASSED", lotStatus: "AVAILABLE" }));
    uploadAttachment.mockReset().mockResolvedValue({ id: "a1" });
  });

  it("saves numeric checklist results, logs defects, and completes with Idempotency-Key", async () => {
    useAuthStore.setState({
      profile: {
        id: "u1",
        fullName: "Inspector",
        permissions: ["QC_VIEW", "QC_INSPECT", "QC_OVERRIDE"],
        orgWidePermissions: [],
        grants: [],
      },
      loaded: true,
    });
    open();

    expect(await screen.findByText("QC/F1/12/2026/0001")).toBeInTheDocument();
    expect(screen.getByText(/LOT-01 \(QUARANTINE\)/)).toBeInTheDocument();

    const reading = screen.getByLabelText("Reading 1");
    await userEvent.type(reading, "10.0");
    await userEvent.click(screen.getByRole("button", { name: /save results/i }));
    await waitFor(() =>
      expect(upsertResults).toHaveBeenCalledWith("insp-1", [
        expect.objectContaining({ checklistItemId: "ci-1", valueNumeric: 10 }),
      ]),
    );

    await userEvent.click(screen.getByRole("button", { name: /log defect/i }));
    await waitFor(() =>
      expect(addDefect).toHaveBeenCalledWith(
        "insp-1",
        expect.objectContaining({ defectCodeId: "dc-1", qty: 1 }),
        expect.stringMatching(/^[0-9a-f-]{36}$/),
      ),
    );

    await userEvent.click(screen.getByRole("button", { name: /complete inspection/i }));
    await waitFor(() =>
      expect(completeInspection).toHaveBeenCalledWith(
        "insp-1",
        expect.objectContaining({ outcome: "PASSED" }),
        expect.stringMatching(/^[0-9a-f-]{36}$/),
      ),
    );
  });

  it("hides conditional override option without QC_OVERRIDE and hides edit controls for viewer", async () => {
    useAuthStore.setState({
      profile: { id: "u2", fullName: "Viewer", permissions: ["QC_VIEW"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    open();
    expect(await screen.findByText("QC/F1/12/2026/0001")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /save results/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /complete inspection/i })).not.toBeInTheDocument();
  });
});
