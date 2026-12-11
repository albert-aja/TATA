export interface LegalEntity { id: string; code: string; name: string; registrationNo?: string | null; active: boolean }
export interface Factory { id: string; code: string; name: string; legalEntityId: string; address?: string | null; timezone: string; active: boolean }
export interface Warehouse { id: string; factoryId: string; code: string; name: string; type: string; active: boolean }

export interface LegalEntityInput { code: string; name: string; registrationNo?: string }
export interface FactoryInput { legalEntityId: string; code: string; name: string; address?: string }
export interface WarehouseInput { code: string; name: string; type: string }

export const WAREHOUSE_TYPES = ["RAW", "WIP", "FG", "QUARANTINE", "SCRAP", "PACKAGING", "MIXED"] as const;
