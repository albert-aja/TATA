# PMS Phase 4e — Actual Production Costing & Variance (ADR-018)

**Status:** Implemented on `main` (2026-12-13)
**Scope:** Append-only `cost.cost_ledger`, `PROVISIONAL → FINAL → SUPERSEDED` `cost.production_cost` (LOT and UNIT serial scopes), completeness checklist + `COST_OVERRIDE` waivers, maker-checker `cost.cost_adjustment` versioning, `cost.production_variance`, dormant outbox events (`pms.cost.production_finalized` / `correction_published`), and `pms-web` actual costing & variance analytics UI.

## Delivered Components

1. **Migration (`V21__actual_production_costing.sql`)**
   - `cost.cost_ledger`: append-only trigger (`trg_cost_ledger_append_only`), unique partial `(wo_id, source_ref)` index for idempotent WO material/labor/machine/overhead auto-posting.
   - `cost.production_cost`: LOT/UNIT cost snapshots with `PROVISIONAL → FINAL → SUPERSEDED` lifecycle, SHA-256 `content_hash`, and `trg_prod_cost_final_immutable` blocking value mutations past `PROVISIONAL`.
   - `cost.production_cost_element` & `cost.production_cost_unit`: protected by immutability triggers checking parent `production_cost.status`.
   - `cost.production_cost_completeness`: tracks `MATERIAL_RECONCILED`, `LABOR_POSTED`, `MACHINE_POSTED`, `OVERHEAD_ALLOCATED`, and `SCRAP_RECORDED`.
   - `cost.cost_adjustment`: JSONB `element_deltas` maker-checker adjustment requests producing immutable new `FINAL` versions.
   - `cost.production_variance`: `MATERIAL_PRICE`, `MATERIAL_USAGE`, `LABOR_RATE`, `LABOR_EFFICIENCY`, `OVERHEAD_SPENDING`, `OVERHEAD_VOLUME`, and `SCRAP` variance breakdown.

2. **Cross-Module Port & Adapter**
   - `com.pms.platform.cost.WorkOrderCostPort`: read-only port exposing WO header, operations, material requirements, and movements (`CONSUME`/`SCRAP`/`OUTPUT` + serials).
   - `com.pms.wo.WorkOrderCostPortAdapter`: JDBC adapter in `com.pms.wo`, preserving module isolation.

3. **Domain Calculation, Services & API (`com.pms.cost`)**
   - `ActualCostCalculation`: pure completeness evaluator, SHA-256 hasher, and 7-type variance split calculator.
   - `ProductionCostService` & `ProductionCostController` (`/api/v1/cost/ledger`, `/api/v1/cost/production`, `/api/v1/cost/production/compute`, `/{id}/waive`, `/{id}/finalize`, `/adjustments`, `/variances`):
     - `PROVISIONAL` computations never publish to `integ.outbox_event`.
     - `finalize` requires `COMPLETED`/`CLOSED` WO, positive `qty_good`, and zero `PENDING` completeness components (or explicit `COST_OVERRIDE` waiver + audit log), emitting `pms.cost.production_finalized`.
     - Post-finalization `cost_adjustment` approval (`COST_ADJUST_APPROVE`, approver ≠ preparer) creates `cost_version + 1` (`FINAL`), supersedes prior version (`SUPERSEDED`), recomputes variances, and emits `pms.cost.correction_published`.
     - `/api/v1/cost/variances` gated by `COST_ANALYZE`.

4. **Web UI (`PMS/pms-web`)**
   - Added `ProductionCostListPage` (`/costing/production`), `ProductionCostDetailPage` (`/costing/production/:id`), and `VarianceAnalyticsPage` (`/costing/variance`), wired in `navigation.ts` and `App.tsx` under `COST_VIEW` and `COST_ANALYZE`.

5. **Verification**
   - Backend (`PMS/pms-backend`): `.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"` passed **95/95 tests** (`StandaloneArchitectureTest` 27/27, `CostOwnershipTest`, `WorkOrderOwnershipTest`, `CostValidationUnitTest`, `ActualCostCalculationUnitTest`, `MigrationFilesTest`); `.\mvnw.cmd test-compile` compiled **250 main + 97 test files** cleanly. `ProductionCostApiIT` (Testcontainers) compiled and awaits Docker Desktop.
   - Web (`PMS/pms-web`): `npm run lint` clean (0 errors); `npm run build` clean (`1299` modules); `npx vitest run --testTimeout=30000 --maxWorkers=2` passed **61 files / 270 tests** (incl. `ProductionCostPages.test.tsx`).
