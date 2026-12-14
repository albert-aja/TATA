# PMS Phase 5b — Production Planning & Basic Scheduling Summary

**Date:** 2026-12-13  
**Branch:** `main`  
**Scope:** Manual production plans → work order generation, single-level BOM material readiness vs. available inventory, workstation capacity & schedule views, and optimistic-locked work order rescheduling (strictly non-financial per A5).

## 1. Database Migration (`V23__production_planning.sql`)
- Created `wo.production_plan` (factory-scoped period plan header with `DRAFT → CONFIRMED → CLOSED` and `CANCELLED` states, versioned locking, zero pricing/valuation fields).
- Created `wo.plan_line` (`item_id`, `planned_qty`, `uom`, `planned_base_qty`, `due_date`, `priority`, `source` in `MANUAL|DEMAND`, `source_ref`, `output_warehouse_id`, `notes`).
- Added nullable `plan_line_id` foreign key on `wo.work_order` (`ix_work_order_plan_line`).
- Seeded `PLAN_VIEW` and `PLAN_MANAGE` permissions (`SUPER_ADMIN` & `FACTORY_MANAGER` granted both; `VIEWER` granted `PLAN_VIEW`).

## 2. Public Read Ports & Org/Inventory Additions
- `com.pms.inventory.StockAvailabilityQuery` & `StockAvailabilityQueryService`: Aggregates non-expired `AVAILABLE` on-hand, reserved, and unreserved stock per item across specified inventory classes inside a factory.
- `com.pms.platform.scope.ShiftDirectory` & `com.pms.org.ShiftService`: Added `plannedMinutesByWorkstation(factoryId, from, to)` and `shiftNetMinutes(...)`, computing workstation net shift capacity from `org.workstation_shift`, `org.shift`, and `org.shift_calendar` overrides.

## 3. Backend (`com.pms.wo`)
- Updated `WorkOrderDtos.java` & `WorkOrderService.java`: exposed `planLineId` on `WorkOrderResponse`, added `createFromPlanLine(...)`, and added optimistic-locked `reschedule(...)`.
- Added `ProductionPlanValidation.java`, `ProductionPlanDtos.java`, `ProductionPlanService.java`, and `ProductionPlanController.java`:
  - `/api/v1/production-plans`: `list`, `get` (enriched with FG availability & linked WOs), `readiness` (single-level approved BOM explosion vs. `RAW`/`PACKAGING`/`FG` available stock + missing BOM warnings), `create`, `update` (`DRAFT` only), `confirm`, `generate-work-orders` (requires both `PLAN_MANAGE` and `WO_MANAGE`; idempotent remaining-quantity conversion), `close`, and `cancel` (blocked while active WOs reference plan lines).
  - `/api/v1/planning/schedule` & `/api/v1/planning/work-orders/{id}/reschedule`: workstation capacity vs. scheduled operation minutes (`utilizationPct`, `overloaded` flag) and horizon WO list with reschedule support.

## 4. Architecture, Unit & Integration Tests
- Updated `WorkOrderOwnershipTest.java` (`production_plan|plan_line`) and `StandaloneArchitectureTest.java` (whitelisted `StockAvailabilityQuery` for `com.pms.wo`).
- Added `ProductionPlanValidationUnitTest.java` and `ShiftNetMinutesUnitTest.java`.
- Added Testcontainers ITs `ProductionPlanApiIT.java` and `ProductionPlanIsolationIT.java`.

## 5. Web UI (`PMS/pms-web/src/features/planning/`)
- Added `types.ts`, `api.ts`, `hooks.ts`, `ProductionPlanListPage.tsx` (`/planning/plans`), `ProductionPlanDetailPage.tsx` (`/planning/plans/:id`), `ScheduleBoardPage.tsx` (`/planning/schedule`), and `PlanningPages.test.tsx`.
- Enabled `Planning` group (`PLAN_VIEW`) in `lib/navigation.ts`, added routes in `App.tsx`, and updated `lib/navigation.test.ts`.

## 6. Verification
- **Backend unit/ArchUnit/ownership (`.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"`):** 102 tests run, 0 failures, 0 errors, 0 skipped (`StandaloneArchitectureTest` 27/27, `WorkOrderOwnershipTest`, `MigrationFilesTest`, `ProductionPlanValidationUnitTest`, `ShiftNetMinutesUnitTest`).
- **Backend compile (`.\mvnw.cmd test-compile`):** 260 main + 104 test source files compiled cleanly (`ProductionPlanApiIT`, `ProductionPlanIsolationIT`, and existing `*IT` await Docker Desktop).
- **Web (`npm run lint`, `npm run build`, `npx vitest run --testTimeout=30000 --maxWorkers=2`):** 0 lint errors, clean production build (`1310 modules transformed`), 63 test files / 278 tests passed.
