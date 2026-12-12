import { apiClient } from "../../lib/apiClient";
import type {
  Shift,
  ShiftCalendarEntry,
  ShiftCalendarInput,
  ShiftCreateInput,
  Workstation,
  WorkstationShift,
  WorkstationShiftInput,
} from "./types";

export const shiftsApi = {
  workstations: (params: { factoryId?: string; active?: boolean } = {}) =>
    apiClient.get<Workstation[]>("/api/v1/workstations", { params }).then((r) => r.data),
  list: (params: { factoryId?: string; active?: boolean; page?: number; size?: number } = {}) =>
    apiClient.get<Shift[]>("/api/v1/shifts", { params }).then((r) => r.data),
  create: (input: ShiftCreateInput) => apiClient.post<Shift>("/api/v1/shifts", input).then((r) => r.data),
  calendar: (params: { factoryId?: string; from?: string; to?: string; page?: number; size?: number } = {}) =>
    apiClient.get<ShiftCalendarEntry[]>("/api/v1/shift-calendar", { params }).then((r) => r.data),
  upsertCalendar: (input: ShiftCalendarInput) =>
    apiClient.put<ShiftCalendarEntry>("/api/v1/shift-calendar", input).then((r) => r.data),
  workstationShifts: (params: { factoryId?: string; workstationId?: string; active?: boolean; page?: number; size?: number } = {}) =>
    apiClient.get<WorkstationShift[]>("/api/v1/workstation-shifts", { params }).then((r) => r.data),
  assignWorkstationShift: (input: WorkstationShiftInput) =>
    apiClient.post<WorkstationShift>("/api/v1/workstation-shifts", input).then((r) => r.data),
  deactivateWorkstationShift: (id: string) =>
    apiClient.post<WorkstationShift>(`/api/v1/workstation-shifts/${id}/deactivate`).then((r) => r.data),
};
