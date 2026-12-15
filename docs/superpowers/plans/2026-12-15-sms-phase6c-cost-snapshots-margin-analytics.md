# SMS Phase 6c: Cost Snapshots, Unit Cost-Basis, Opening Cost, Margin Analytics & Price Approval — Implementation Summary

> **Status:** Implemented on `main` (2026-12-15)  
> **Architecture references:** `docs/architecture/03-integration-contracts.md` (§4.9–§4.11), `docs/architecture/14-revised-roadmap.md` (§2, B10), `docs/architecture/15-adr-018-costing-and-margin-analytics.md` (ADR-018)

---

## 1. Scope Implemented

### 1.1 Database Migration (`SMS/core-backend/src/main/resources/db/migration/V48__cost_snapshots_and_margin_analytics.sql`)
- **Immutability trigger:** `fn_reject_immutable_row_mutation()` blocking `UPDATE`/`DELETE` on immutable snapshot/margin/price-approval child tables.
- **PMS Cost Snapshots & Reconciliation:**
  - `mfg_cost_snapshot` (unique `uq_mfg_cost_snapshot_key (partner_id, cost_type, source_cost_ref, cost_version)`), insert-only trigger
  - `mfg_cost_snapshot_element` (insert-only breakdown elements per snapshot)
  - `mfg_cost_reconciliation_alert` (`VERSION_GAP`, `STALE_SNAPSHOT`, `MISSING_SNAPSHOT`, `DIGEST_MISMATCH`, `OPEN → RESOLVED`)
- **Opening Cost Entries & Basis Transitions:**
  - `opening_cost_entry` (`KNOWN` | `ESTIMATED` | `ZERO_COST_DECLARED`, CHECK constraints for `KNOWN` evidence ref, `ESTIMATED` basis text, non-zero check on `ZERO_COST_DECLARED`, and `maker != checker` four-eyes separation)
  - `cost_basis_transition` (audit trail linking unit `ESTIMATED → KNOWN` transitions via `EXACT_AUTO` or `MANUAL_CLAIM` + approver)
- **Purchase Reference & Commercial Margins:**
  - `purchase_cost_reference` (latest/history forward commercial cost basis for imported/purchased products, never retroactively changing prior `margin_record`s)
  - `margin_record` (`PROVISIONAL` → `ADJUSTMENT`, insert-only trigger + `uq_margin_record_first`, recording `net_price`, `cost_amount`, `gross_profit`, `gross_margin_pct`, `markup_pct`, `cost_status`, `cost_origin`, `cost_type`, and optional `unlinked_reason` such as `CURRENCY_MISMATCH`)
- **Margin Policies & Price Approval Workflow:**
  - `margin_threshold_policy` & `margin_threshold_band` (`PASS` / `WARNING` / `BLOCK`)
  - `price_approval_case`, insert-only `price_approval_line`, and append-only `price_approval_event`
- **RBAC (`OWNER`-Only Cost/Margin Permissions):**
  - Seeded `COST_VIEW`, `MARGIN_VIEW`, `COST_MANAGE`, `MARGIN_POLICY_MANAGE`, `COST_APPROVE`, `MARGIN_ANALYZE`, `MARGIN_OVERRIDE`, assigned strictly to `OWNER`.

### 1.2 Backend Modules (`SMS/core-backend/src/main/java/com/sms/costing/` & Hooks)
- `CostSnapshotIngestionService`: ingests `pms.cost.standard_revision.published`, `pms.cost.production_finalized` (`LOT` and `UNIT`), and `pms.cost.correction_published`; tracks `VERSION_GAP` alerts; auto-transitions matching `ESTIMATED` opening entries on `EXACT_AUTO`; verifies partner digest (`reconcileWithPartnerDigest`).
- `UnitCostBasisService`: resolves unit cost basis in precedence order (exact serial/unit `FINAL` production snapshot → exact lot `FINAL` production snapshot → approved `KNOWN` / auto-upgraded opening entry → `STANDARD` snapshot → `ESTIMATED` opening entry → `PURCHASE` reference → `UNKNOWN`/`PENDING`) and provides forward purchase cost lookup.
- `MarginCalculator` & `MarginRecognitionService` + `MarginRecognitionHook`: computes net selling price (excluding financing interest), gross profit, `grossMarginPct`, and `markupPct` (`null` percentages on `PENDING`/`UNKNOWN` or `CURRENCY_MISMATCH`); automatically recognizes immutable `FIRST` margin records on sales delivery (`DeliveryService.deliverOrder`) and storefront pickup (`StorefrontPickupService.verifyHandover`), and creates `ADJUSTMENT` margin records when PMS `CORRECTION` snapshots arrive.
- `OpeningCostAndPolicyService`: four-eyes opening cost lifecycle (`DRAFT → SUBMITTED → APPROVED/REJECTED`), manual claim transitions, purchase cost references, and margin threshold policy evaluation (`PASS`/`WARNING`/`BLOCK`).
- `PriceApprovalCaseService` & `ApprovalService` guard: evaluates discounted sales orders against `margin_threshold_band`, hides raw unit cost / margin % from non-`MARGIN_VIEW` viewers via `PriceApprovalCaseResponse.redacted()`, blocks direct `ApprovalService.decideStep` on `PRICE_APPROVAL_CASE`, and routes approval/rejection/override via `ApprovalService.decideStepForPriceApprovalCase` with explicit `requestId`.
- `CostingController` (`/api/costs/*`), `MarginController` (`/api/margins/*`), and `PriceApprovalCaseController` (`/api/price-approval-cases/*`).
- `IntegrationPartnerInboundService`: updated `handshake()` to return `supportedCostEventTypes` and `receiveEvent()` to dispatch `pms.cost.*` events to `CostSnapshotIngestionService`.
- **Commission Isolation:** Verified via unit test (`PriceApprovalAndIsolationTest.commissionModuleNeverReferencesCostingOrMarginData`) that `com.sms.payroll` does not reference `com.sms.costing` or `margin_record`.

### 1.3 Web UI (`SMS/sms-web`)
- Added `features/costing/types.ts`, `api.ts`, `CostMarginPage.tsx`, and `CostMarginPage.test.tsx`.
- Wired `/costing-margins` in `App.tsx`, `Cost & Margin` under `Finance & people` in `AppLayout.tsx`, `CommandPalette.tsx`, `AppLayout.test.tsx`, and 36 bilingual EN/ID translations in `lib/locale.ts`.

---

## 2. Verification Summary
- **SMS Backend (`SMS/core-backend`):** `.\mvnw.cmd test "-Dtest=!*IntegrationTest,!SmsBackendApplicationTests"` -> **263/263 tests passed (`Failures: 0, Errors: 0, Skipped: 0, BUILD SUCCESS`)** across 683 main + 52 test compiled files.
- **SMS Web (`SMS/sms-web`):** ESLint (`0` errors on changed files), `tsc --noEmit` (`0` errors on changed files), `vite build` (`13,561` modules cleanly built), focused Vitest (`4` files / `11` tests passing across `CostMarginPage.test.tsx`, `AppLayout.test.tsx`, `PmsIntegrationPage.test.tsx`, `locale.test.tsx`), and `localizationCoverage.test.ts` (`0` hits on changed files).
