import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const plans = vi.fn();
const defectCodes = vi.fn();
const activatePlan = vi.fn();
const archivePlan = vi.fn();
const newPlanVersion = vi.fn();

vi.mock("./api", () => ({
  qcApi: {
    plans: (p: unknown) => plans(p),
    defectCodes: (a?: boolean) => defectCodes(a),
    activatePlan: (id: string) => activatePlan(id),
    archivePlan: (id: string) => archivePlan(id),
    newPlanVersion: (id: string) => newPlanVersion(id),
    createPlan: vi.fn(),
    createDefectCode: vi.fn(),
    updateDefectCode: vi.fn(),
  },
}));

vi.mock("../items/api", () => ({
  itemsApi: {
    list: vi.fn().mockResolvedValue([]),
    categories: vi.fn().mockResolvedValue([]),
  },
}));

import { useAuthStore } from "../../store/authStore";
import { renderWithProviders } from "../../test/renderWithProviders";
import InspectionPlanListPage from "./InspectionPlanListPage";

describe("InspectionPlanListPage", () => {
  beforeEach(() => {
    plans.mockReset().mockResolvedValue([
      {
        id: "p1",
        code: "QC-IN-1",
        name: "Incoming Steel",
        appliesTo: "INCOMING",
        itemId: "i1",
        itemCode: "RM-01",
        categoryId: null,
        categoryCode: null,
        planVersion: 1,
        status: "DRAFT",
        itemCount: 2,
        updatedAt: "2026-12-13T09:00:00Z",
      },
      {
        id: "p2",
        code: "QC-FIN-1",
        name: "Final Check",
        appliesTo: "FINAL",
        itemId: "i2",
        itemCode: "FG-01",
        categoryId: null,
        categoryCode: null,
        planVersion: 1,
        status: "ACTIVE",
        itemCount: 3,
        updatedAt: "2026-12-13T09:00:00Z",
      },
    ]);
    defectCodes.mockReset().mockResolvedValue([
      { id: "d1", code: "DIM-OUT", name: "Dimensional out of spec", category: "DIMENSIONAL", defaultSeverity: "MAJOR", active: true },
    ]);
    activatePlan.mockReset().mockResolvedValue({});
    archivePlan.mockReset().mockResolvedValue({});
    newPlanVersion.mockReset().mockResolvedValue({});
  });

  it("hides management actions for viewer or factory-scoped QC_PLAN_MANAGE", async () => {
    useAuthStore.setState({
      profile: { id: "u1", fullName: "Viewer", permissions: ["QC_VIEW", "QC_PLAN_MANAGE"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    renderWithProviders(<InspectionPlanListPage />);
    expect(await screen.findByText("QC-IN-1")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /new plan/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /activate/i })).not.toBeInTheDocument();
  });

  it("allows org-wide manager to activate, version, archive plans and view defect codes", async () => {
    useAuthStore.setState({
      profile: {
        id: "u2",
        fullName: "Admin",
        permissions: ["QC_VIEW", "QC_PLAN_MANAGE"],
        orgWidePermissions: ["QC_PLAN_MANAGE"],
        grants: [],
      },
      loaded: true,
    });
    renderWithProviders(<InspectionPlanListPage />);
    expect(await screen.findByText("QC-IN-1")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: /^activate$/i }));
    await waitFor(() => expect(activatePlan).toHaveBeenCalledWith("p1"));

    await userEvent.click(screen.getByRole("button", { name: /new version/i }));
    await waitFor(() => expect(newPlanVersion).toHaveBeenCalledWith("p2"));

    await userEvent.click(screen.getByRole("tab", { name: /defect codes/i }));
    expect(await screen.findByText("DIM-OUT")).toBeInTheDocument();
  });
});
