import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const listEvents = vi.fn();
const startDowntime = vi.fn();
const stopDowntime = vi.fn();
const listCategories = vi.fn();
const createCategory = vi.fn();

vi.mock("./api", () => ({
  downtimeApi: {
    events: (p: unknown) => listEvents(p),
    start: (k: string, b: unknown) => startDowntime(k, b),
    stop: (id: string, k: string, b: unknown) => stopDowntime(id, k, b),
    categories: (a?: boolean) => listCategories(a),
    createCategory: (b: unknown) => createCategory(b),
  },
}));
vi.mock("../shifts/api", () => ({
  shiftsApi: {
    workstations: vi.fn().mockResolvedValue([{ id: "ws1", factoryId: "fa", code: "LINE-1", name: "Line 1", type: "LINE", active: true }]),
  },
}));
vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([{ id: "fa", code: "FA", name: "Factory A", legalEntityId: "le", timezone: "UTC", active: true }]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import DowntimePage from "./DowntimePage";

function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "u", fullName: "U", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}

describe("DowntimePage", () => {
  beforeEach(() => {
    listCategories.mockReset().mockResolvedValue([
      { id: "c1", code: "MECH", name: "Mechanical failure", planned: false, active: true },
    ]);
    listEvents.mockReset().mockResolvedValue([
      { id: "e1", factoryId: "fa", workstationId: "ws1", workstationCode: "LINE-1", woId: null, woNo: "WO-1", shiftId: null, categoryId: "c1", categoryCode: "MECH", planned: false, reason: "Belt slip", startedAt: "2026-12-12T08:00:00Z", endedAt: null, durationSeconds: null, recordedBy: "u", stoppedBy: null, duplicate: false },
    ]);
    startDowntime.mockReset().mockResolvedValue({});
    stopDowntime.mockReset().mockResolvedValue({});
    createCategory.mockReset().mockResolvedValue({});
  });

  it("renders open downtime events and hides controls without record permission", async () => {
    as(["DOWNTIME_VIEW"]);
    renderWithProviders(<DowntimePage />);
    expect(await screen.findByText("Belt slip")).toBeInTheDocument();
    expect(screen.getAllByText("MECH").length).toBeGreaterThanOrEqual(2);
    expect(screen.queryByRole("button", { name: /start downtime/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /stop/i })).not.toBeInTheDocument();
  });

  it("records start and stop downtime with Idempotency-Key", async () => {
    as(["DOWNTIME_VIEW", "DOWNTIME_RECORD", "DOWNTIME_MANAGE"]);
    renderWithProviders(<DowntimePage />);
    await screen.findByText("Belt slip");

    await userEvent.type(screen.getByLabelText("Reason"), "Sensor fault");
    await userEvent.click(screen.getByRole("button", { name: /start downtime/i }));
    await vi.waitFor(() => expect(startDowntime).toHaveBeenCalledWith(expect.any(String), expect.objectContaining({ workstationId: "ws1", categoryCode: "MECH", reason: "Sensor fault" })));

    await userEvent.click(screen.getByRole("button", { name: /^stop$/i }));
    await vi.waitFor(() => expect(stopDowntime).toHaveBeenCalledWith("e1", expect.any(String), {}));
  });
});
