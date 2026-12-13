import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const inspections = vi.fn();
const createInspection = vi.fn();

vi.mock("./api", () => ({
  qcApi: {
    inspections: (p: unknown) => inspections(p),
    createInspection: (input: unknown, key: string) => createInspection(input, key),
  },
}));

vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([{ id: "f1", code: "F1", name: "Factory 1" }]),
  },
}));

vi.mock("../items/api", () => ({
  itemsApi: {
    list: vi.fn().mockResolvedValue([{ id: "i1", code: "RM-01", name: "Raw Steel" }]),
  },
}));

import { useAuthStore } from "../../store/authStore";
import { renderWithProviders } from "../../test/renderWithProviders";
import InspectionListPage from "./InspectionListPage";

describe("InspectionListPage", () => {
  beforeEach(() => {
    inspections.mockReset().mockResolvedValue([
      {
        id: "insp-1",
        no: "QC/F1/12/2026/0001",
        factoryId: "f1",
        inspectionType: "INCOMING",
        subjectType: "RECEIPT_LINE",
        subjectId: "rl-1",
        itemId: "i1",
        itemCode: "RM-01",
        itemName: "Raw Steel",
        lotId: "lot-1",
        lotNo: "LOT-01",
        status: "OPEN",
        planCode: "QC-IN-1",
        planVersion: 1,
        startedAt: "2026-12-13T08:00:00Z",
        completedAt: null,
      },
    ]);
    createInspection.mockReset().mockResolvedValue({ id: "insp-2" });
  });

  it("renders inspections and hides New inspection without QC_INSPECT", async () => {
    useAuthStore.setState({
      profile: { id: "u1", fullName: "Viewer", permissions: ["QC_VIEW"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    renderWithProviders(<InspectionListPage />);
    expect(await screen.findByText("QC/F1/12/2026/0001")).toBeInTheDocument();
    expect(screen.getByText("LOT-01")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /new inspection/i })).not.toBeInTheDocument();
  });

  it("opens New inspection dialog and creates inspection with Idempotency-Key", async () => {
    useAuthStore.setState({
      profile: { id: "u2", fullName: "Inspector", permissions: ["QC_VIEW", "QC_INSPECT"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    renderWithProviders(<InspectionListPage />);
    await userEvent.click(await screen.findByRole("button", { name: /new inspection/i }));

    await userEvent.click(await screen.findByRole("combobox", { name: /item/i }));
    await userEvent.click(await screen.findByRole("option", { name: /rm-01/i }));
    await userEvent.click(screen.getByRole("button", { name: /start inspection/i }));

    await waitFor(() =>
      expect(createInspection).toHaveBeenCalledWith(
        expect.objectContaining({ factoryId: "f1", itemId: "i1" }),
        expect.stringMatching(/^[0-9a-f-]{36}$/),
      ),
    );
  });
});
