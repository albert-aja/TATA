import { describe, expect, it } from "vitest";
import { NAV_GROUPS, visibleNav } from "./navigation";

const paths = (perms: string[], orgWide: string[] = perms) =>
  visibleNav((p) => perms.includes(p), (p) => orgWide.includes(p)).flatMap((g) => g.items.map((i) => i.path));

describe("navigation", () => {
  it("shows only Home to a user with no permissions", () => {
    expect(paths([])).toEqual(["/"]);
  });

  it("shows Factories with ORG_VIEW but not the staff pages", () => {
    expect(paths(["ORG_VIEW"])).toEqual(["/", "/admin/factories"]);
  });

  it("shows Approvals with APPROVAL_VIEW", () => {
    expect(paths(["APPROVAL_VIEW"])).toEqual(["/", "/approvals"]);
  });

  it("shows Staff and Roles with STAFF_VIEW", () => {
    expect(paths(["STAFF_VIEW"])).toEqual(["/", "/admin/staff", "/admin/roles"]);
  });

  it("shows System health only when OPS_VIEW is held organization-wide", () => {
    expect(paths(["OPS_VIEW"])).toEqual(["/", "/admin/ops"]);
    expect(paths(["OPS_VIEW"], [])).toEqual(["/"]);
  });

  it("shows Integration only when INTEG_VIEW is held organization-wide", () => {
    expect(paths(["INTEG_VIEW"])).toEqual(["/", "/admin/integration"]);
    expect(paths(["INTEG_VIEW"], [])).toEqual(["/"]);
  });

  it("hides Staff and Roles when STAFF_VIEW is held only for part of the organization", () => {
    expect(paths(["STAFF_VIEW", "ORG_VIEW"], [])).toEqual(["/", "/admin/factories"]);
  });

  it("shows the item pages with ITEM_VIEW only", () => {
    expect(paths(["ITEM_VIEW"])).toEqual(["/", "/items", "/items/setup"]);
    expect(paths(["ORG_VIEW"])).not.toContain("/items");
  });

  it("shows the warehouse pages with INV_VIEW (scoped permission, not organization-wide)", () => {
    expect(paths(["INV_VIEW"], [])).toEqual([
      "/",
      "/warehouse/stock",
      "/warehouse/ledger",
      "/warehouse/adjustments",
      "/warehouse/pallets",
      "/warehouse/putaway",
      "/warehouse/transfers",
      "/warehouse/counts",
    ]);
    expect(paths(["ORG_VIEW"])).not.toContain("/warehouse/stock");
  });

  it("shows the quality pages with QC_VIEW (scoped permission)", () => {
    expect(paths(["QC_VIEW"], [])).toEqual(["/", "/quality/inspections", "/quality/plans", "/quality/ncr", "/quality/recalls"]);
    expect(paths(["ORG_VIEW"])).not.toContain("/quality/inspections");
  });

  it("shows the costing pages with COST_VIEW and variance with COST_ANALYZE", () => {
    expect(paths(["COST_VIEW"], [])).toEqual(["/", "/costing/standards", "/costing/rates", "/costing/overhead", "/costing/production"]);
    expect(paths(["COST_VIEW", "COST_ANALYZE"], [])).toEqual([
      "/", "/costing/standards", "/costing/rates", "/costing/overhead", "/costing/production", "/costing/variance",
    ]);
    expect(paths(["ORG_VIEW"])).not.toContain("/costing/standards");
  });

  it("shows the shipping pages with SHIP_VIEW", () => {
    expect(paths(["SHIP_VIEW"], [])).toEqual(["/", "/shipping/shipments", "/shipping/parties"]);
    expect(paths(["ORG_VIEW"])).not.toContain("/shipping/shipments");
  });

  it("shows the planning pages with PLAN_VIEW", () => {
    expect(paths(["PLAN_VIEW"], [])).toEqual(["/", "/planning/plans", "/planning/schedule"]);
    expect(paths(["ORG_VIEW"])).not.toContain("/planning/plans");
  });

  it("shows the reports page with REPORT_VIEW", () => {
    expect(paths(["REPORT_VIEW"], [])).toEqual(["/", "/reports"]);
    expect(paths(["ORG_VIEW"])).not.toContain("/reports");
  });

  it("never returns items that are not implemented yet, nor empty groups", () => {
    const all = visibleNav(() => true, () => true);
    expect(all.flatMap((g) => g.items).every((i) => i.enabled)).toBe(true);
    expect(all.every((g) => g.items.length > 0)).toBe(true);
  });

  it("keeps the planned groups defined for later phases", () => {
    const labels = NAV_GROUPS.map((g) => g.label);
    expect(labels).toEqual(expect.arrayContaining(["Home", "Planning", "Work Orders", "Items & BOM", "Warehouse", "Quality", "Shipping", "Costing", "Reports", "Admin"]));
  });
});
