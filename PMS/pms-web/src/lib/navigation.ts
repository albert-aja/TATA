export interface NavItem {
  path: string;
  label: string;
  /** Permission needed to SEE the entry. UI only — the backend still enforces access. */
  permission?: string;
  /** The backend needs this permission organization-wide, so the entry is hidden when it is only held for part of the organization. */
  orgWide?: boolean;
  /** false = planned for a later phase; never rendered. */
  enabled: boolean;
}

export interface NavGroup {
  label: string;
  items: NavItem[];
}

/** Menu structure from docs/feature-recommendations.md §3.1. Only Home and Admin exist in Phase 1. */
export const NAV_GROUPS: NavGroup[] = [
  {
    label: "Home",
    items: [
      { path: "/", label: "Home", enabled: true },
      { path: "/approvals", label: "Approvals", permission: "APPROVAL_VIEW", enabled: true },
      { path: "/notifications", label: "Notifications", permission: "NOTIF_VIEW", enabled: true },
    ],
  },
  {
    label: "Planning",
    items: [
      { path: "/planning/plans", label: "Production plans", permission: "PLAN_VIEW", enabled: true },
      { path: "/planning/schedule", label: "Schedule & load", permission: "PLAN_VIEW", enabled: true },
    ],
  },
  {
    label: "Work Orders",
    items: [
      { path: "/work-orders", label: "Work orders", permission: "WO_VIEW", enabled: true },
      { path: "/station", label: "Station mode", permission: "WO_VIEW", enabled: true },
      { path: "/shifts", label: "Shifts & schedules", permission: "SHIFT_VIEW", enabled: true },
      { path: "/downtime", label: "Downtime log", permission: "DOWNTIME_VIEW", enabled: true },
    ],
  },
  {
    label: "Items & BOM",
    items: [
      { path: "/items", label: "Items", permission: "ITEM_VIEW", enabled: true },
      { path: "/items/setup", label: "Units & categories", permission: "ITEM_VIEW", enabled: true },
      { path: "/bom", label: "Bills of material", permission: "BOM_VIEW", enabled: true },
      { path: "/routing", label: "Routings", permission: "ROUTING_VIEW", enabled: true },
    ],
  },
  {
    label: "Warehouse",
    items: [
      { path: "/warehouse/stock", label: "Stock", permission: "INV_VIEW", enabled: true },
      { path: "/warehouse/ledger", label: "Ledger", permission: "INV_VIEW", enabled: true },
      { path: "/warehouse/adjustments", label: "Adjustments", permission: "INV_VIEW", enabled: true },
      { path: "/warehouse/pallets", label: "Pallets", permission: "INV_VIEW", enabled: true },
      { path: "/warehouse/putaway", label: "Putaway", permission: "INV_VIEW", enabled: true },
      { path: "/warehouse/transfers", label: "Transfers", permission: "INV_VIEW", enabled: true },
      { path: "/warehouse/counts", label: "Stock counts", permission: "INV_VIEW", enabled: true },
    ],
  },
  {
    label: "Procurement",
    items: [
      { path: "/procurement/suppliers", label: "Suppliers", permission: "PROC_VIEW", enabled: true },
      { path: "/procurement/purchase-orders", label: "Purchase orders", permission: "PROC_VIEW", enabled: true },
      { path: "/procurement/receipts", label: "Goods receipts", permission: "PROC_VIEW", enabled: true },
      { path: "/procurement/supplier-returns", label: "Supplier returns", permission: "PROC_VIEW", enabled: true },
    ],
  },
  {
    label: "Quality",
    items: [
      { path: "/quality/inspections", label: "Inspections", permission: "QC_VIEW", enabled: true },
      { path: "/quality/plans", label: "Inspection plans", permission: "QC_VIEW", enabled: true },
      { path: "/quality/ncr", label: "NCR & rework", permission: "QC_VIEW", enabled: true },
      { path: "/quality/recalls", label: "Recalls", permission: "QC_VIEW", enabled: true },
    ],
  },
  {
    label: "Shipping",
    items: [
      { path: "/shipping/shipments", label: "Shipments", permission: "SHIP_VIEW", enabled: true },
      { path: "/shipping/parties", label: "Ship-to parties", permission: "SHIP_VIEW", enabled: true },
    ],
  },
  {
    label: "Costing",
    items: [
      { path: "/costing/standards", label: "Standard costs", permission: "COST_VIEW", enabled: true },
      { path: "/costing/rates", label: "Labor & machine rates", permission: "COST_VIEW", enabled: true },
      { path: "/costing/overhead", label: "Overhead pools", permission: "COST_VIEW", enabled: true },
      { path: "/costing/production", label: "Production costs", permission: "COST_VIEW", enabled: true },
      { path: "/costing/variance", label: "Variance analytics", permission: "COST_ANALYZE", enabled: true },
    ],
  },
  {
    label: "Reports",
    items: [{ path: "/reports", label: "Operational reports", permission: "REPORT_VIEW", enabled: true }],
  },
  {
    label: "Admin",
    items: [
      { path: "/admin/factories", label: "Factories", permission: "ORG_VIEW", enabled: true },
      { path: "/admin/staff", label: "Staff", permission: "STAFF_VIEW", orgWide: true, enabled: true },
      { path: "/admin/roles", label: "Roles & scopes", permission: "STAFF_VIEW", orgWide: true, enabled: true },
      { path: "/admin/integration", label: "Integration", permission: "INTEG_VIEW", orgWide: true, enabled: true },
      { path: "/admin/ops", label: "System health", permission: "OPS_VIEW", orgWide: true, enabled: true },
    ],
  },
];

export function visibleNav(
  hasPermission: (permission: string) => boolean,
  hasOrgWide: (permission: string) => boolean,
): NavGroup[] {
  return NAV_GROUPS.map((g) => ({
    ...g,
    items: g.items.filter((i) => i.enabled && (!i.permission || (i.orgWide ? hasOrgWide(i.permission) : hasPermission(i.permission)))),
  })).filter((g) => g.items.length > 0);
}
