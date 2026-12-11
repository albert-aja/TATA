export interface LegalEntity { id: string; code: string; name: string; registrationNo?: string | null; active: boolean }
export interface Factory { id: string; code: string; name: string; legalEntityId: string; address?: string | null; timezone: string; active: boolean }
export interface Warehouse { id: string; factoryId: string; code: string; name: string; type: string; active: boolean }

export interface LegalEntityInput { code: string; name: string; registrationNo?: string }
export interface FactoryInput { legalEntityId: string; code: string; name: string; address?: string }
export interface WarehouseInput { code: string; name: string; type: string }

export const WAREHOUSE_TYPES = ["RAW", "WIP", "FG", "QUARANTINE", "SCRAP", "PACKAGING", "MIXED"] as const;

export interface Bin {
  id: string;
  warehouseId: string;
  code: string;
  zone?: string | null;
  aisle?: string | null;
  rack?: string | null;
  level?: string | null;
  position?: string | null;
  binType?: string | null;
  capacityNote?: string | null;
  active: boolean;
}
export interface BinInput { code: string; zone?: string; aisle?: string; rack?: string; level?: string; position?: string; binType?: string; capacityNote?: string }
