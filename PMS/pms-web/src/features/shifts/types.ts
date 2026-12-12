export interface Workstation {
  id: string;
  factoryId: string;
  code: string;
  name: string;
  type: string;
  active: boolean;
}

export interface Shift {
  id: string;
  factoryId: string;
  code: string;
  name: string;
  startTime: string;
  endTime: string;
  breakMinutes: number;
  crossesMidnight: boolean;
  active: boolean;
  version: number;
}

export interface ShiftCreateInput {
  factoryId: string;
  code: string;
  name: string;
  startTime: string;
  endTime: string;
  breakMinutes: number;
  crossesMidnight: boolean;
}

export interface ShiftCalendarEntry {
  id: string;
  factoryId: string;
  shiftDate: string;
  shiftId: string;
  shiftCode: string;
  shiftName: string;
  working: boolean;
  note?: string | null;
}

export interface ShiftCalendarInput {
  factoryId: string;
  shiftDate: string;
  shiftId: string;
  isWorking: boolean;
  note?: string;
}

export interface WorkstationShift {
  id: string;
  factoryId: string;
  workstationId: string;
  workstationCode: string;
  workstationName: string;
  shiftId: string;
  shiftCode: string;
  shiftName: string;
  effectiveFrom: string;
  effectiveTo?: string | null;
  active: boolean;
}

export interface WorkstationShiftInput {
  workstationId: string;
  shiftId: string;
  effectiveFrom: string;
  effectiveTo?: string;
}
