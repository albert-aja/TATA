export const ITEM_KINDS = ["RAW_MATERIAL", "PACKAGING", "SEMI_FINISHED", "FINISHED_GOOD", "CONSUMABLE", "BY_PRODUCT"] as const;
export type ItemKind = (typeof ITEM_KINDS)[number];
export type ItemStatus = "ACTIVE" | "INACTIVE";
export const COST_GRANULARITIES = ["LOT", "UNIT"] as const;
export type CostGranularity = (typeof COST_GRANULARITIES)[number];

export const KIND_LABELS: Record<ItemKind, string> = {
  RAW_MATERIAL: "Raw material",
  PACKAGING: "Packaging",
  SEMI_FINISHED: "Semi-finished",
  FINISHED_GOOD: "Finished good",
  CONSUMABLE: "Consumable",
  BY_PRODUCT: "By-product",
};

export interface Item {
  id: string;
  code: string;
  name: string;
  kind: ItemKind;
  categoryId: string | null;
  baseUom: string;
  isLotTracked: boolean;
  isSerialTracked: boolean;
  lotPolicy?: Record<string, unknown> | null;
  serialPolicy?: Record<string, unknown> | null;
  shelfLifeDays?: number | null;
  gtin?: string | null;
  isPurchased: boolean;
  isManufactured: boolean;
  isSoldExternally: boolean;
  costGranularity?: CostGranularity;
  status: ItemStatus;
  attributes?: Record<string, unknown>;
  version: number;
}

/** Fields sent when creating an item. */
export interface ItemInput {
  code: string;
  name: string;
  kind: ItemKind;
  baseUom: string;
  categoryId?: string | null;
  isLotTracked: boolean;
  isSerialTracked: boolean;
  shelfLifeDays?: number | null;
  gtin?: string | null;
  isPurchased: boolean;
  isManufactured: boolean;
  isSoldExternally: boolean;
  costGranularity?: CostGranularity;
}

/** Fields sent when updating an item (code, kind and base unit never change). */
export interface ItemUpdateInput extends Omit<ItemInput, "code" | "kind" | "baseUom"> {
  version: number;
}

export interface ItemListParams { kind?: ItemKind; q?: string; status?: ItemStatus }

export interface Uom { code: string; name: string; dimension: "COUNT" | "MASS" | "LENGTH" | "VOLUME" | "PACK" }
export interface Conversion { id: string; itemId: string | null; fromUom: string; toUom: string; factor: number }
export interface Category { id: string; code: string; name: string; parentId: string | null; active: boolean; version: number }

export interface ItemFactoryRow {
  itemId: string;
  factoryId: string;
  active: boolean;
  defaultWarehouseId: string | null;
  reorderPoint: number | null;
  safetyStock: number | null;
}
export interface ItemFactoryInput {
  active: boolean;
  defaultWarehouseId?: string | null;
  reorderPoint?: number | null;
  safetyStock?: number | null;
}
