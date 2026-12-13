# PMS Phase 4d — Costing Foundation (ADR-018)

**Status:** Implemented on `main` (2026-12-13)
**Scope:** Operational manufacturing costing foundation (`V20__costing_foundation.sql`, `com.pms.cost`, `com.pms.item` evolution, `pms-web` costing UI). Zero accounting postings, valuation columns, or transfer-pricing tables.

## Delivered Components

1. **Migration (`V20__costing_foundation.sql`)**
   - Dropped legacy `item.item.standard_cost` and added `item.item.cost_granularity` (`LOT` | `UNIT`, default `LOT`).
   - Created `cost` schema:
     - `cost.lifecycle_history` (append-only, `BEFORE UPDATE OR DELETE` trigger).
     - `cost.cost_rate` (`LABOR` | `MACHINE`, workstation-specific or factory default, effective-dated, SHA-256 `content_hash`, immutability trigger when non-`DRAFT`).
     - `cost.overhead_pool` & `cost.overhead_allocation_rule` (`LABOR_HOURS`, `MACHINE_HOURS`, `PRODUCTION_QTY`, `DIRECT_LABOR_COST`, `DIRECT_MATERIAL_COST`, effective-dated, immutability trigger when non-`DRAFT`).
     - `cost.standard_cost_series`, `cost.standard_cost_revision` (`REVISION` | `CORRECTION`, `MANUFACTURED` | `ASSEMBLED`, BOM/routing version refs, immutability trigger), and `cost.standard_cost_element` (`MATERIAL`, `LABOR`, `MACHINE`, `OVERHEAD`, immutability trigger against parent revision status).
   - Seeded all 10 `COST_*` permissions (`COST_VIEW`, `COST_RATE_MANAGE`, `COST_OVERHEAD_CONFIG`, `COST_STD_PREPARE`, `COST_STD_APPROVE`, `COST_ADJUST`, `COST_ADJUST_APPROVE`, `COST_ACTUAL_FINALIZE`, `COST_ANALYZE`, `COST_OVERRIDE`) granted to `SUPER_ADMIN` only (no default grant to `FACTORY_MANAGER` per ADR-018 §15.6).

2. **Item & Scope Directories (`com.pms.platform.scope`, `com.pms.org`, `com.pms.item`)**
   - Extended `FactoryDirectory.FactoryRef` & `OrgScopeCatalog` to expose `legalEntityId` and `legalEntityCode`.
   - Replaced `Item.standardCost` with `CostGranularity` (`UNIT` requires `isSerialTracked == true`) and extended `ItemInfo` with `gtin` and `costGranularity`.

3. **Costing Domain, APIs & Scheduled Activation (`com.pms.cost`)**
   - `CostValidation`: IDR-only guard (`CURRENCY_MISMATCH`), maker-checker (`preparedBy != actor`), SHA-256 canonical hashing, and deterministic BOM + Routing + Rates + Overhead roll-up calculator (`computeRollup`, derived `COMPONENT_STANDARD` for subassemblies, strict error on missing component cost).
   - `CostRateService`/`CostRateController` (`/api/v1/cost/rates`), `OverheadService`/`OverheadController` (`/api/v1/cost/overhead-pools`, `/api/v1/cost/overhead-rules`), `StandardCostService`/`StandardCostController` (`/api/v1/cost/standards`).
   - Revision approval verifies `contentHash`, transitions to `EFFECTIVE` / `APPROVED` (superseding prior `EFFECTIVE`), and publishes `pms.cost.standard_revision.published` or `pms.cost.correction_published` to dormant `integ.outbox_event`.
   - `CostEffectivityJobService`: advisory-locked hourly job transitioning due `APPROVED` rows to `EFFECTIVE`.
   - Exposed `StandardCostQuery` for Phase 4e actual costing & variance.

4. **Web Costing UI (`PMS/pms-web`)**
   - Replaced item `standardCost` field with `Cost granularity` selector in `ItemFormDialog` and added `Unit costing` chip in `ItemDetailPage`.
   - Built `CostRatesPage` (`/costing/rates`), `OverheadPoolsPage` (`/costing/overhead`), `StandardCostListPage` (`/costing/standards`), `StandardCostDetailPage` (`/costing/standards/:id`), and enabled the `Costing` navigation group gated by `COST_VIEW`.

5. **Verification**
   - Backend (`PMS/pms-backend`): `.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"` passed **93/93 tests** (`StandaloneArchitectureTest` 27/27, `CostOwnershipTest`, `CostValidationUnitTest`, `MigrationFilesTest`); `.\mvnw.cmd test-compile` compiled **237 main + 95 test files** cleanly. Testcontainers `*IT` (`CostApiIT`, `CostIsolationIT`) compiled and await Docker Desktop.
   - Web (`PMS/pms-web`): `npx vitest run --testTimeout=30000 --maxWorkers=2` passed **60 files / 267 tests** (`CostingPages.test.tsx`, `ItemFormDialog.test.tsx`, `navigation.test.ts`, etc.); `npm run lint` passed (0 errors); `npm run build` succeeded (`1296` modules).
