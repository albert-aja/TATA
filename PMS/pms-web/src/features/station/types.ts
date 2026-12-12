import type { DowntimeCategory, DowntimeEvent } from "../downtime/types";

export interface StationShift {
  id: string;
  code: string;
  name: string;
  startTime: string;
  endTime: string;
  breakMinutes: number;
  crossesMidnight: boolean;
}

export interface StationWorkOrder {
  id: string;
  no: string;
  itemId: string;
  itemCode: string;
  itemName: string;
  plannedQty: number;
  completedBaseQty: number;
  scrapQty: number;
  uom: string;
  status: string;
  priority: number;
  outputWarehouseId?: string | null;
  operationSeq: number;
  operationName: string;
}

export interface StationView {
  workstation: {
    id: string;
    factoryId: string;
    code: string;
    name: string;
    type?: string | null;
    active: boolean;
  };
  currentShift?: StationShift | null;
  workOrders: StationWorkOrder[];
  openDowntime?: DowntimeEvent | null;
  downtimeCategories: DowntimeCategory[];
}
