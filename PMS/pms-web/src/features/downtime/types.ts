export interface DowntimeCategory {
  id: string;
  code: string;
  name: string;
  planned: boolean;
  active: boolean;
}

export interface DowntimeCategoryInput {
  code: string;
  name: string;
  planned: boolean;
}

export interface DowntimeEvent {
  id: string;
  factoryId: string;
  workstationId: string;
  workstationCode: string;
  woId?: string | null;
  woNo?: string | null;
  shiftId?: string | null;
  categoryId: string;
  categoryCode: string;
  planned: boolean;
  reason?: string | null;
  startedAt: string;
  endedAt?: string | null;
  durationSeconds?: number | null;
  recordedBy: string;
  stoppedBy?: string | null;
  duplicate: boolean;
}

export interface StartDowntimeInput {
  workstationId: string;
  categoryCode: string;
  woId?: string;
  reason?: string;
}

export interface StopDowntimeInput {
  reason?: string;
}
