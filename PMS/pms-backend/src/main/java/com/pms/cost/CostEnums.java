package com.pms.cost;

enum CostLifecycleStatus {
    DRAFT,
    SUBMITTED,
    APPROVED,
    EFFECTIVE,
    SUPERSEDED
}

enum CostRateType {
    LABOR,
    MACHINE
}

enum OverheadAllocationBasis {
    LABOR_HOURS,
    MACHINE_HOURS,
    PRODUCTION_QTY,
    DIRECT_LABOR_COST,
    DIRECT_MATERIAL_COST
}

enum StandardRevisionKind {
    REVISION,
    CORRECTION
}

enum CostingBasis {
    MANUFACTURED,
    ASSEMBLED
}

enum CostElementType {
    MATERIAL,
    LABOR,
    MACHINE,
    OVERHEAD
}

enum CostPriceSource {
    MOVING_AVG,
    LAST_PURCHASE,
    MANUAL,
    RATE,
    OVERHEAD_RULE,
    COMPONENT_STANDARD
}

enum CostLifecycleEntityType {
    COST_RATE,
    OVERHEAD_RULE,
    STANDARD_REVISION
}

enum ActualCostElement {
    MATERIAL,
    LABOR,
    MACHINE,
    OVERHEAD,
    SCRAP
}

enum InventoryCostState {
    RAW,
    WIP,
    FG,
    SCRAP
}

enum ProductionCostScope {
    LOT,
    UNIT
}

enum ProductionCostStatus {
    PROVISIONAL,
    FINAL,
    SUPERSEDED
}

enum CompletenessComponent {
    MATERIAL_RECONCILED,
    LABOR_POSTED,
    MACHINE_POSTED,
    OVERHEAD_ALLOCATED,
    SCRAP_RECORDED
}

enum CompletenessState {
    PENDING,
    COMPLETE,
    WAIVED
}

enum CostAdjustmentStatus {
    DRAFT,
    SUBMITTED,
    APPROVED,
    REJECTED
}

enum VarianceType {
    MATERIAL_PRICE,
    MATERIAL_USAGE,
    LABOR_RATE,
    LABOR_EFFICIENCY,
    OVERHEAD_SPENDING,
    OVERHEAD_VOLUME,
    SCRAP
}
