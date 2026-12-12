import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const listShifts = vi.fn();
const createShift = vi.fn();
const listCalendar = vi.fn();
const listWorkstationShifts = vi.fn();
const listWorkstations = vi.fn();
const assignWorkstationShift = vi.fn();
const deactivateWorkstationShift = vi.fn();

vi.mock("./api", () => ({
  shiftsApi: {
    list: (p: unknown) => listShifts(p),
    create: (b: unknown) => createShift(b),
    calendar: (p: unknown) => listCalendar(p),
    upsertCalendar: vi.fn(),
    workstationShifts: (p: unknown) => listWorkstationShifts(p),
    workstations: (p: unknown) => listWorkstations(p),
    assignWorkstationShift: (b: unknown) => assignWorkstationShift(b),
    deactivateWorkstationShift: (id: string) => deactivateWorkstationShift(id),
  },
}));
vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([{ id: "fa", code: "FA", name: "Factory A", legalEntityId: "le", timezone: "UTC", active: true }]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import ShiftsPage from "./ShiftsPage";

function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "u", fullName: "U", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}

describe("ShiftsPage", () => {
  beforeEach(() => {
    listShifts.mockReset().mockResolvedValue([
      { id: "s1", factoryId: "fa", code: "DAY-1", name: "Day Shift", startTime: "06:00:00", endTime: "14:00:00", breakMinutes: 30, crossesMidnight: false, active: true, version: 0 },
    ]);
    createShift.mockReset().mockResolvedValue({
      id: "s2", factoryId: "fa", code: "NIGHT-1", name: "Night Shift", startTime: "22:00:00", endTime: "06:00:00", breakMinutes: 30, crossesMidnight: true, active: true, version: 0,
    });
    listCalendar.mockReset().mockResolvedValue([
      { id: "c1", factoryId: "fa", shiftDate: "2026-12-25", shiftId: "s1", shiftCode: "DAY-1", shiftName: "Day Shift", working: false, note: "Holiday" },
    ]);
    listWorkstations.mockReset().mockResolvedValue([
      { id: "ws1", factoryId: "fa", code: "LINE-1", name: "Assembly Line 1", type: "LINE", active: true },
    ]);
    listWorkstationShifts.mockReset().mockResolvedValue([
      { id: "wsa1", factoryId: "fa", workstationId: "ws1", workstationCode: "LINE-1", workstationName: "Assembly Line 1", shiftId: "s1", shiftCode: "DAY-1", shiftName: "Day Shift", effectiveFrom: "2026-12-01", effectiveTo: null, active: true },
    ]);
    deactivateWorkstationShift.mockReset().mockResolvedValue({});
  });

  it("renders shifts, calendar overrides, and workstation assignments", async () => {
    as(["SHIFT_VIEW"]);
    renderWithProviders(<ShiftsPage />);
    expect(await screen.findByText("DAY-1")).toBeInTheDocument();
    expect(screen.getByText("Day Shift")).toBeInTheDocument();
    expect(screen.getByText("Holiday")).toBeInTheDocument();
    expect(screen.getByText(/LINE-1/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /add shift/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /deactivate/i })).not.toBeInTheDocument();
  });

  it("allows creating a shift and deactivating an assignment with SHIFT_MANAGE", async () => {
    as(["SHIFT_VIEW", "SHIFT_MANAGE"]);
    renderWithProviders(<ShiftsPage />);
    await screen.findByText("DAY-1");

    await userEvent.type(screen.getByLabelText("Shift code"), "NIGHT-1");
    await userEvent.type(screen.getByLabelText("Shift name"), "Night Shift");
    await userEvent.click(screen.getByRole("button", { name: /add shift/i }));
    await vi.waitFor(() => expect(createShift).toHaveBeenCalledWith(expect.objectContaining({ code: "NIGHT-1", name: "Night Shift" })));

    await userEvent.click(screen.getByRole("button", { name: /deactivate/i }));
    await vi.waitFor(() => expect(deactivateWorkstationShift).toHaveBeenCalledWith("wsa1"));
  });
});
