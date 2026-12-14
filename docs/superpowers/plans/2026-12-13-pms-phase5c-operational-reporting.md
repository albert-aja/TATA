# PMS Phase 5c — Operational Reporting, OEE-lite & Exports Summary

**Date:** 2026-12-13  
**Branch:** `main`  
**Scope:** Factory-scoped operational reports (Inventory Summary, Dispatch Summary, Production WIP/Yield/Scrap/On-Time WO, OEE-lite with strict anti-misleading guards per doc 10 §4.3, QC Trends, and Cost Variance CSV export) plus unified tabbed `Reports` UI (`pms-web`). Zero pricing/valuation columns on non-cost reports per A5.

## 1. Database Migration (`V24__operational_reporting.sql`) & Shared Export Utilities
- Seeded `REPORT_VIEW` and `REPORT_EXPORT` permissions (`SUPER_ADMIN` & `FACTORY_MANAGER` granted both; `VIEWER` granted `REPORT_VIEW`).
- Created `com.pms.platform.web.CsvExport`: RFC-4180 compliant CSV generator with spreadsheet formula-injection neutralization (`=`, `+`, `-`, `@`, `\t`, `\r` prefixed with `'` on text cells while keeping `Number`/`Boolean` values unprefixed) and `text/csv` attachment headers (`X-Content-Type-Options: nosniff`).
- Extended `com.pms.routing.RoutingQuery` & `RoutingQueryService`: added `idealCycleSecondsByOperationIds(Collection<UUID>)` reading `rtg.routing_operation.ideal_cycle_seconds`.

## 2. Backend Module-Owned Report Endpoints
- **Inventory & Dispatch (`com.pms.inventory` — `InventoryReportDtos`, `InventoryReportService`, `InventoryReportController`)**:
  - `GET /api/v1/reports/inventory` & `.csv` (`REPORT_VIEW`/`REPORT_EXPORT` + `INV_VIEW`): summarizes on-hand, reserved, available (non-quarantined/non-rejected/non-expired), quarantined, expired quantities and lot counts across permitted factory/warehouse scopes.
  - `GET /api/v1/reports/dispatch` & `.csv` (`REPORT_VIEW`/`REPORT_EXPORT` + `SHIP_VIEW`): summarizes shipment counts, pallet counts, dispatched base qty, and received base qty grouped by `(transfer_type, status)` over a configurable horizon (zero pricing/valuation fields per A5).
- **Production & OEE-lite (`com.pms.wo` — `OeeCalculator`, `ProductionReportDtos`, `ProductionReportService`, `ProductionReportController`)**:
  - `GET /api/v1/reports/production` & `.csv` (`REPORT_VIEW`/`REPORT_EXPORT` + `WO_VIEW`): summarizes active work orders, open virtual WIP base qty, period `OUTPUT`/`SCRAP` movements, item-level yield percentages, and on-time vs. late completed work orders.
  - `GET /api/v1/reports/oee` & `.csv` (`REPORT_VIEW`/`REPORT_EXPORT` + `WO_VIEW`): computes Availability × Performance × Quality per active workstation from `ShiftDirectory.plannedMinutesByWorkstation`, clamped `wo.downtime_event`, period `OUTPUT`/`wo.wo_defect`, and `RoutingQuery.idealCycleSecondsByOperationIds`, enforcing doc 10 §4.3 anti-misleading guards (`INSUFFICIENT_DATA` on missing shift calendar coverage, stale unclosed downtime, zero net run time, zero production output, or missing `ideal_cycle_seconds`).
- **Quality Trends (`com.pms.qc` — `QcReportDtos`, `QcReportService`, `QcReportController`)**:
  - `GET /api/v1/reports/quality` & `.csv` (`REPORT_VIEW`/`REPORT_EXPORT` + `QC_VIEW`): summarizes inspection pass rates by stage (`INCOMING`, `IN_PROCESS`, `FINAL`), open NCRs/recalls, and top defect codes.
- **Cost Variance CSV (`com.pms.cost` — `CostReportController`)**:
  - `GET /api/v1/reports/cost-variance.csv` (`REPORT_EXPORT` + `COST_ANALYZE`): exports `ProductionCostService.variances(...)` rows.

## 3. Web UI (`PMS/pms-web/src/features/reports/`) & Navigation
- Enabled `Reports` group (`REPORT_VIEW` → `/reports`) in `lib/navigation.ts` and `App.tsx`, updating `lib/navigation.test.ts`.
- Created `types.ts`, `api.ts` (including blob download helper), `hooks.ts`, `ReportsPage.tsx` (permission-gated tabs for `Inventory`, `Production & WIP`, `OEE-lite`, `Quality`, `Dispatch`, `Cost variance`, KPI cards, OEE `"Insufficient data"` warning chips + reasons, and `REPORT_EXPORT`-gated `Export CSV` button), and `ReportsPage.test.tsx`.

## 4. Verification
- **Backend unit/ArchUnit/ownership (`.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"`):** 106 tests run, 0 failures, 0 errors, 0 skipped (`StandaloneArchitectureTest` 27/27, all `*OwnershipTest`, `MigrationFilesTest`, `CsvExportUnitTest`, `OeeCalculatorUnitTest`, etc.).
- **Backend compile (`.\mvnw.cmd test-compile`):** 272 main + 107 test source files compiled cleanly (`OperationalReportsApiIT` compiled, awaiting Docker Desktop).
- **Web (`npm run lint`, `npm run build`, `npx vitest run --testTimeout=30000 --maxWorkers=2`):** 0 lint errors, clean production build (`1313 modules transformed`), 64 test files / 281 tests passed.
