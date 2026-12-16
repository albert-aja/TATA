# 14 — Revised Delivery Roadmap

> Status: **Proposed — for review before substantial new implementation starts.** Date: 2026-12-12. This document **supersedes the phase list in doc 05 §2** as the plan of record once approved; doc 05 keeps the base-code plan and risk register and points here. The approved feature scope of Phases 0–7 is preserved; only dependencies, ordering of foundations and pilot-readiness work are added.

## 1. Naming and status vocabulary

**Phase names.** Delivery phases are **Phase 0–7** (this document). The architecture documents 01–06 were produced in five analysis *steps*; their titles are renamed "Step 1–5" so "Phase" always means delivery. Slices used by the code base: Phase 2: **2a** item master · **2b** inventory core · **2c-1** procurement and goods receipt · **2c-2** pallets, putaway, labels · **2c-3** internal transfer and stock count · **2d** mobile: **2d-shell** (login, scan, lookup, offline queue) and **2d-flows** (receive, putaway, transfer, count, label print). Phase 3: **3a** BOM · **3b** routing · **3c-1** work orders · **3c-2** work-order execution.

**Status vocabulary** (a feature gets the status it has earned; schema or documents alone never make it "implemented"):

| Status | Meaning |
|---|---|
| Proposed | Idea or recommendation, not agreed |
| Designed | Written design exists, awaiting approval |
| Approved | Design approved by the product owner |
| In development | Code is being written on a branch, not merged |
| Implemented | Code merged on `main` |
| Tested | Automated tests pass on `main` (and, where the design requires it, manual/UAT verification is recorded) |
| Production-ready | Tested **plus** security validation, backup/restore proof, operational runbook and pilot sign-off |

## 2. Current status of the code base (re-verified against `main` at commit `5eb0a9b`, 2026-12-12)

Test counts come from the progress notes written by the authoring agent in doc 05; they were **not re-run** in this review. "Implemented" means merged on `main`.

| Item | Status | Evidence |
|---|---|---|
| Phase 0 documents (01–06) | Designed (approval not recorded) | docs say "Draft for approval" |
| Phase 0 event envelope | Designed (new) | `contracts/events/envelope.schema.json` |
| Phase 0 CI skeleton | **Not done**: no CI configuration exists | no `.github` directory |
| Phase 1 platform foundation | Implemented; tests reported (110 backend, 59 web) | `main` |
| Phase 2a item master, 2b inventory core | Implemented; tests reported (231 backend, 131 web) | `main` |
| Phase 2c-1 procurement and goods receipt | Implemented | `V8__procurement.sql`, `procurement/` |
| Phase 2c-2 pallets, putaway, labels | Implemented. **Pallet codes are SSCC-18 only, with a default company prefix `0614141`** (finding F-1) | `V9__pallets_putaway.sql`, `inventory/Sscc.java` |
| **Phase 2c-3 internal transfer and stock count** | **Not started**: only movement-kind names exist | no transfer or count code in `inventory/` |
| Phase 3a BOM, 3b routing | Implemented; tests reported (264 and 285 backend) | `V10__bom.sql`, `V11__routing.sql` |
| Phase 3c-1 work orders (release with snapshot, hold, resume, cancel) | Implemented | `V12__work_orders.sql` |
| Phase 3c-2 work-order execution (issue, return, consume, scrap, output, complete) and genealogy view | Implemented | `V13__work_order_execution.sql`, `wo/WorkOrderExecutionController` |
| Phase 3c-3 material reservations, expiry/quarantine issue guard, output `serial_policy`, serial/lot/pallet trace, `start`/`defects`, doc 08 error codes & pagination | Implemented & tested on `main` | `main`, `V14__wo_reservations_serials_guards.sql` |
| Phase 3d `pms-mobile` work-order lookup/scan, execution (start, complete, consume, scrap, output, defects) via offline queue, genealogy trace | Implemented & widget/unit tested on `main` (not run on device) | `main`, `pms-mobile` |
| Phase 3e-1 shift definitions, calendars, workstation shifts, `ideal_cycle_seconds`, downtime categories & idempotent start/stop | Implemented & tested on `main` (backend, web, mobile) | `main`, `V15__shift_downtime.sql` |
| Phase 3e-2 Station mode (backend endpoint, mobile offline-queued Station screen, web standalone `/station` kiosk) | Implemented & tested on `main` | `main` |
| Phase 3e-3 scheduled reorder & expiry jobs (advisory lock + job run log) & `/api/v1/replenishment-signals` | Implemented & tested on `main` | `main`, `V16__reorder_expiry_jobs.sql` |
| Phase 3e-4 factory-scoped in-app notifications (`LOW_STOCK`, `LOT_EXPIRING`, `LOT_EXPIRED`, `WO_ON_HOLD`, `APPROVAL_WAITING`) across backend, web & mobile | Implemented & tested on `main` (merged from `feat/pms-phase3e4-notifications`: 444 backend, 249 web, 49 mobile) | `main`, `V17__notifications.sql` |
| Phase 4a Quality Core (defect codes, inspection plans/checklists, inspections, results, defects, `AttachmentStore` photos, incoming GRN quarantine & lot release/reject/expiry extension, `QC_FAILED` notification, web UI) | Implemented on `main`; backend unit/ArchUnit + web pass; `*IT` (`QcApiIT`, `IncomingQcFlowIT`, `QcIsolationIT`) compiled, awaiting Docker Desktop | `main`, `V18__quality_core.sql`, `com.pms.qc`, `features/qc` |
| Phase 4b NCR, Rework, Supplier Return & Recall Foundation (`qc.ncr`, `qc.rework_request`, `proc.supplier_return*`, `qc.recall*`, `ProductionGenealogyPort`, web UI) | Implemented on `main`; backend unit/ArchUnit (85) + web (262) pass; `*IT` (`NcrReworkApiIT`, `RecallApiIT`, `SupplierReturnApiIT`) compiled, awaiting Docker Desktop | `main`, `V19__ncr_returns_recall.sql`, `com.pms.qc`, `com.pms.procurement` |
| Phase 4c Mobile QC Inspection Flows (`pms-mobile` `/qc/inspections`, checklist/defect/photo offline queue, `DevicePhotoPicker` via `image_picker` camera + gallery) | Implemented on `main`; `flutter analyze` (0 issues) + `flutter test` (66/66) pass; physical Android device smoke check deferred | `main`, `pms-mobile` `lib/features/qc/`, `lib/core/media/` |
| Phase 4d Costing Foundation (`cost.cost_rate`, `cost.overhead_pool*`, `cost.standard_cost_*`, item `cost_granularity`, `COST_*` permissions, web costing UI) | Implemented on `main`; backend unit/ArchUnit (93) + web (60 files / 267 tests, lint, build) pass; `*IT` (`CostApiIT`, `CostIsolationIT`) compiled, awaiting Docker Desktop | `main`, `V20__costing_foundation.sql`, `com.pms.cost`, `features/cost` |
| Phase 4e Actual Production Costing & Variance (`cost.cost_ledger`, `cost.production_cost*`, `cost.cost_adjustment`, `cost.production_variance`, `WorkOrderCostPort`, web UI) | Implemented on `main`; backend unit/ArchUnit (95) + web (61 files / 270 tests, lint, build) pass; `*IT` (`ProductionCostApiIT`) compiled, awaiting Docker Desktop | `main`, `V21__actual_production_costing.sql`, `com.pms.cost`, `features/cost` |
| Phase 5a Dispatch & Shipments (`inv.ship_to_party`, `inv.shipment*`, `ShipmentService`, `pms.shipment.dispatched`, `SHIP_*`, web shipping UI) | Implemented on `main`; backend unit/ArchUnit (98) + web (62 files / 274 tests, lint, build) pass; `*IT` (`ShipmentApiIT`, `ShipmentIsolationIT`) compiled, awaiting Docker Desktop | `main`, `V22__dispatch_shipments.sql`, `com.pms.inventory`, `features/shipping` |
| Phase 5b Production Planning & Basic Scheduling (`wo.production_plan*`, `StockAvailabilityQuery`, readiness, WO generation, schedule/load, `PLAN_*`, web planning UI) | Implemented on `main`; backend unit/ArchUnit (102) + web (63 files / 278 tests, lint, build) pass; `*IT` (`ProductionPlanApiIT`, `ProductionPlanIsolationIT`) compiled, awaiting Docker Desktop | `main`, `V23__production_planning.sql`, `com.pms.wo`, `features/planning` |
| Phase 5c Operational Reporting, OEE-lite & Exports (`/api/v1/reports/*`, `OeeCalculator`, `CsvExport`, `REPORT_*`, web `/reports` hub) | Implemented on `main`; backend unit/ArchUnit (106) + web (64 files / 281 tests, lint, build) pass; `*IT` (`OperationalReportsApiIT`) compiled, awaiting Docker Desktop | `main`, `V24__operational_reporting.sql`, `com.pms.{inventory,wo,qc,cost}`, `features/reports` |
| Phase 5d Pilot Hardening, Backups & Runbooks (`CorrelationIdFilter`, `OpsHealthService`, probes, CORS/headers, Docker, `PMS/ops/`, runbooks, web `/admin/ops`) | Implemented on `main`; backend unit/ArchUnit (109) + web (65 files / 283 tests, lint, build) pass; `*IT` (`OpsHealthApiIT`, `CorsIT`) compiled, awaiting Docker Desktop | `main`, `V25__pilot_hardening.sql`, `com.pms.platform.ops`, `features/ops`, `docs/runbooks/` |
| Phase 2d-shell (`pms-mobile`) | Implemented & unit/widget-tested on `main` (not run on a device) | `main`, `pms-mobile` |
| Phase 2d-flows | **Implemented on `main`** (receive, putaway, transfer, count, label print, offline queue + `Edit & resend`) | `main`, `pms-mobile` |
| Phase 6a (Contracts v1 & PMS Integration Module) | **Implemented on `main`** (`contracts/` v1 schemas + OpenAPI finalized, `V26__integration_module.sql`, `HmacIntegrationAuth`, `HttpOutboxSender`, `ShipmentIntegrationPortAdapter`, `CostIntegrationPortAdapter`, `/integration/v1/*` + `/api/v1/integration/*`, web `/admin/integration`); backend 111/111 + web 66 files / 286 tests + lint/build pass; `IntegrationApiIT` compiled, awaiting Docker Desktop | `main`, `contracts/`, `V26__integration_module.sql`, `com.pms.platform.integration`, `features/integration` |
| Phase 6b (SMS Inbound Shipments, Linking & Mobile Receipt) | **Implemented on `main`** (`V47__pms_integration_inbound_shipments.sql`, `com.sms.integration`, `/integration/v1/*` + `/api/v1/pms-integration/*`, discrete `StockUnit` trace expansion, `sms-web` `/pms-integration`, `workerapp-mobile` `/inbound-receiving`); backend 253/253 + `sms-web` focused 4 files / 12 tests (38 functional files pass excl. legacy l10n audit) + vite build clean + mobile `inbound_receipt_screen_test` & ARB coverage pass | `main`, `SMS/core-backend` `V47`, `com.sms.integration`, `sms-web` `features/integration`, `workerapp-mobile` |
| Phase 6c (SMS Cost Snapshots, Unit Cost-Basis, Opening Cost, Margin Analytics & Price Approval) | **Implemented on `main`** (`V48__cost_snapshots_and_margin_analytics.sql`, `com.sms.costing`, `pms.cost.*` ingestion, unit cost-basis resolution, `opening_cost_entry` + `EXACT_AUTO` transitions, insert-only `margin_record` on delivery/pickup, `margin_threshold_policy*`, `price_approval_case*`, `OWNER`-only permissions, `sms-web` `/costing-margins`); backend 263/263 unit/migration tests pass (`*IntegrationTest` compiled, awaiting Docker Desktop) | `main`, `SMS/core-backend` `V48`, `com.sms.costing`, `sms-web` `features/costing` |
| Phase 6d (Cross-System Contract, Replay & Chaos Verification) | **Implemented on `main`** (`contracts/` 8 aligned v1 schemas, `CostSnapshotIngestionService` `UNIT`/gap/hash-mismatch hardening, `IntegrationOutboxService` `replay` conflict guard + `/api/v1/pms-integration/health`, PMS `ContractSchemasUnitTest` + `IntegrationChaosAndReplayUnitTest` 115/115 pass, SMS `ContractSchemasAndWireCompatibilityTest` + `IntegrationChaosAndReplayTest` 269/269 pass, `PMS/ops/integration-verify-drill.{ps1,sh}`, Runbook `04-cross-system-integration-and-chaos-drill.md`; `*IT`/`*IntegrationTest` & live staging drill await Docker/staging) | `docs/superpowers/plans/2026-12-15-phase6d-cross-system-contract-replay-chaos.md`, `contracts/`, `PMS/ops/`, `docs/runbooks/` |
| Idempotency standard | **Implemented on `main` (A1)**: `V30__idempotency_keys.sql`, merged `wo/Idempotency` into `platform/idempotency`, `IdempotencyService` + `RequestFingerprint` + `IdempotencyPurgeJob` (90-day retention), `AdjustmentController` (`create`, `submit`, mandatory `approve`, `reject`, `cancel`), full-payload fingerprint + `Idempotency-Replayed: true` on GRN/PO/pallet/putaway creates | `V30__idempotency_keys.sql`, `com.pms.platform.idempotency`, `AdjustmentController` |
| Shared approval foundation | **Implemented on `main` (A4)**: `V29__approval_foundation.sql`, `com.pms.approval`, `/api/v1/approvals*` & `/api/v1/approval-policies*`, ArchUnit + `ApprovalOwnershipTest`, `ADJUSTMENT`/`PURCHASE_ORDER`/`BOM_VERSION`/`ROUTING_VERSION`/`STOCK_COUNT` migrated behind thin facades, Web `/approvals` inbox + policy UI & Mobile `/approvals` offline-capable inbox | `V29__approval_foundation.sql`, `com.pms.approval`, `features/approvals` |
| API standards (pagination, error codes, correlation id) | **Implemented on `main` (A2)**: `ApiError` (`correlationId`, `fieldErrors`), `GlobalExceptionHandler`, `ApiAuthenticationEntryPoint` (`NOT_A_PMS_STAFF`), `AppVersionFilter` (`426 UPGRADE_REQUIRED`), `Pagination` (`X-Total-Count` + keyset `X-Next-Cursor` on `/stock/ledger` + whitelisted `sort`), `PMS/ops/nginx-rate-limit.conf` | `com.pms.platform.web.{ApiError,GlobalExceptionHandler,CorrelationIdFilter,AppVersionFilter,Pagination}`, `com.pms.platform.identity.ApiAuthenticationEntryPoint`, `PMS/ops/nginx-rate-limit.conf` |
| Notifications, expiry/reorder jobs, downtime data | **Implemented & tested on stacked 3e branches** (`notif.*`, `platform.job_run_log`, `inv.replenishment_signal`, `org.shift*`, `wo.downtime*`); import framework, opening balance, shipment export still designed only | `V15`–`V17`, `notification/`, `ExpiryJobService`, `ReorderJobService`, `ShiftService`, `DowntimeService` |

### 2.1 Findings on `main` that need action

| # | Finding | Action | Roadmap |
|---|---|---|---|
| F-1 | `Sscc` is the only pallet-code generator and `pms.sscc.company-prefix` defaults to `0614141`. That looks like the sample prefix used in GS1 documentation, not a registered company prefix (to verify). This conflicts with the approved default S-3 (internal codes first, pluggable strategy). A default prefix can put look-alike SSCC numbers on real pallets | Make the prefix **required configuration with no default**, add `PalletCodeStrategy` (`INTERNAL` default, `SSCC18` when a registered prefix exists), keep existing codes valid | B4c (new) |
| F-2 | Idempotency header is used on goods receipt, PO, pallets, putaway and work-order execution, and stock-changing calls reject a missing key. Gaps: **adjustments still ignore the key** (including `approve`, which posts stock); `wo/Idempotency.java` is a second copy of the helper in `platform/idempotency`; no full-payload fingerprint, no stored-response replay, no retention | **Resolved in A1**: `wo/Idempotency.java` merged into `platform/idempotency`; `V30__idempotency_keys.sql` + `IdempotencyService` + `RequestFingerprint` + `IdempotencyPurgeJob` (90d); `AdjustmentController` retrofitted (`approve` mandatory); full-payload fingerprint + `Idempotency-Replayed: true` added to GRN/PO/pallet/putaway creates | **Implemented on `main` (A1)** |
| F-3 | Approval is hand-written in adjustments, purchase orders, BOM versions and routing versions | **Resolved for core docs in A4 (`V29`, `com.pms.approval`)**: `AdjustmentService`, `PurchaseOrderService`, `BomService`, `RoutingService`, and `StockCountService` migrated onto `ApprovalService` + `ApprovalOutcomeHandler` behind thin facades (secondary types `SUPPLIER_RETURN`/`NCR`/`COST` remain follow-up plug-ins) | **Implemented on `main` (A4)** |
| F-4 | `ApiError` still has no machine `code`, `correlationId` or field errors; no list endpoint paginates; Phase 3 added more list endpoints | **Resolved in A2**: `ApiError` adds `correlationId` & `fieldErrors`; `ApiAuthenticationEntryPoint` returns `NOT_A_PMS_STAFF` / `UNAUTHORIZED` JSON; `AppVersionFilter` enforces `426 UPGRADE_REQUIRED`; `Pagination` (`page`/`size`/`X-Total-Count`, keyset `X-Next-Cursor` on `/stock/ledger`, whitelisted `sort`) applied across list endpoints; `PMS/ops/nginx-rate-limit.conf` added | **Implemented on `main` (A2)** |
| F-5 | No CI exists although the code base now has 13 migrations, three modules of Phase 3 and several hundred tests | A6 becomes urgent | A6 |
| F-6 | Phase 3 work-order execution already posts stock (issue, return, consume, scrap, output). The reorder/expiry guard (doc 10 §2.3) is not in the posting service, so an expired lot can be issued to a work order | **Resolved in 3c-3 & 3e-3 (`PostingGuardsIT`, `ScheduledJobsIT`)**: `InventoryPostingService` blocks `QUARANTINE`/`REJECTED`/`EXPIRED` (or `expires_at <= now`); `INV_EXPIRED_OVERRIDE` overrides expiry with reason; `ExpiryJobService` transitions expired `AVAILABLE` lots to `EXPIRED` | Resolved (3c-3, 3e-3) |

## 3. Preserved decisions (unchanged by this plan)
SMS and PMS are independent systems with separate backends and databases · Supabase Auth shared, JWT identity-only, roles and scopes per system · independent product catalogs with optional links · serial and lot tracking with pallets as a separate logistics concept · SMS keeps discrete stock units (lot goods become individual units with source lot) · inventories stay separate, shipment-based integration · physical transfer, valuation and settlement stay separate layers · **no tax, invoicing, accounting postings or intercompany settlement now** · no MRP, finance subsystem or microservices now · mobile is first-class with offline · integration never makes either system depend on the other for standalone operation. Nothing in docs 08–14 reverses these; the approval module, notifications and import framework are **PMS-internal** and do not touch SMS.

## 4. Roadmap items

Priority: **P0** do now · **P1** this phase · **P2** next phase · **P3** future. Type: **Blocker** (later work or the pilot cannot proceed without it) or **Enhancement**.

### A. Immediate foundational corrections (finish before or with Phase 2c)

| ID | Item | Phase | Pri | Depends on | Scope | Acceptance criteria | Type |
|---|---|---|---|---|---|---|---|
| A1 | **Idempotency standard** (doc 08 §1) | 2c | P0 | — | **Implemented on `main`**: `V30__idempotency_keys.sql`, `wo/Idempotency` merged into `platform/idempotency`, `IdempotencyService` + `RequestFingerprint` (sorted keys + normalized numbers SHA-256) + `IdempotencyPurgeJob` (90-day purge), `IDEMPOTENCY_KEY_INVALID` / `IDEMPOTENCY_KEY_REUSED` error codes, `AdjustmentController` retrofitted (`approve` mandatory), full-payload fingerprint + `Idempotency-Replayed: true` on GRN/PO/pallet/putaway creates (`148/148` backend unit/ArchUnit pass; `*IT` await Docker) | All tests in doc 08 §1.7 pass incl. 20-parallel-request test; `approve` and every stock-affecting endpoint rejects a missing key | **Implemented on `main`** |
| A2 | **API standards** (doc 08 §2) | 2c | P0/P1 | — | **Implemented on `main`**: `ApiError` (`code`, `correlationId`, `fieldErrors`, `retryable`, `details`), `ApiAuthenticationEntryPoint` (`NOT_A_PMS_STAFF`), `AppVersionFilter` (`X-App-Version`/`X-App-Platform` -> `426 UPGRADE_REQUIRED`), `Pagination` (`page`/`size`/`X-Total-Count`, keyset `after` + `X-Next-Cursor` on `/stock/ledger`, whitelisted `sort`), CORS headers updated, `PMS/ops/nginx-rate-limit.conf` (`142/142` backend unit/ArchUnit pass) | New endpoints comply; 5 business error codes mobile needs exist; every unbounded list paginated | **Implemented on `main`** |
| A3 | **Event contracts** (doc 08 §3) | 2c (CI) / 5 (shipment schemas) | P1 | A6 | **Implemented on `main`**: 8 finalized v1 schemas + `integration-v1.yaml` in `contracts/`, standalone validator `contracts/validate.py` (schema structure, naming/versioning, shipment boundary guard), CI workflow `.github/workflows/contracts.yml`, plus PMS `ContractSchemasUnitTest` & SMS `ContractSchemasAndWireCompatibilityTest` | CI fails on an invalid schema; envelope reviewed by SMS owner | **Implemented on `main`** |
| A4 | **Shared approval foundation** (doc 09) | next | P1 | A1 | **Implemented on `main` (`V29`, `com.pms.approval`)**: extracted policy-driven multi-step engine, `ApprovalOutcomeHandler`, `/api/v1/approvals*` + `/api/v1/approval-policies*`, migrated `ADJUSTMENT`, `PURCHASE_ORDER`, `BOM_VERSION`, `ROUTING_VERSION`, and `STOCK_COUNT` behind thin facades, plus Web & Mobile inbox UIs (`134/134` backend unit/ArchUnit + `291/291` web + `60/60` mobile pass; `ApprovalApiIT` compiled, awaits Docker) | Doc 09 acceptance; no migrated module holds approval-state logic; ArchUnit + `ApprovalOwnershipTest` pass | **Implemented on `main`** |
| A5 | **Documentation reconciliation** | now | P0 | — | **Implemented on `main`**: doc 07 §5 checklist complete; `docs/architecture/README.md`, `07-gap-review.md` §6.4 (`M-8`/`M-9`/`M-12`), `14-revised-roadmap.md`, `contracts/README.md`, and `PMS/README.md` reconciled with `main` | Docs agree with code and each other (checklist in doc 07 §5) | **Implemented on `main`** |
| A6 | **CI/CD foundation** (doc 11 §3) | 2c | **P0** | — | PR pipeline (backend, web, mobile, contracts, secret scan), staging deploy skeleton | Every PR runs all suites; main deploys to staging | **Blocker** for pilot readiness |
| A7 | **Encrypted mobile queue** (doc 11 §4.4) | 2d-flows (start) | P1 | — | **Implemented on `main` (`EncryptedCommandStore`, `SecureQueueKeyStore`)**: replaced plaintext JSON `FileCommandStore` with AES-256-GCM + OS keystore (`flutter_secure_storage` + `cryptography`), auto-migrates/shreds legacy `command_queue.json`, and wipes queue + key on explicit Sign out (`flutter analyze` 0 issues, `flutter test` `69/69` pass; Android device verification remains) | Plaintext removed; tamper & wrong-key fail closed; Sign out wipes queue while 401 preserves it | **Implemented on `main`** |
| A8 | **RLS spike** (doc 11 §4.2; decision T-2) | now (before Phase 4) | P1 | A5 | **Spike documented & scripted on `main` (`ADR-023` Conditional Go)**: `PMS/ops/rls-spike/rls_spike.sql`, `RlsSpikeIT.java` (compiled, awaits Docker Desktop), and 10-point acceptance checklist + residual risks in `docs/architecture/adr/ADR-023-rls-spike-and-isolation.md` | The 10-point acceptance list in doc 11 §4.2 answered in writing; go/no-go ADR with residual risks | **Spike complete (live `RlsSpikeIT` awaits Docker)** |

### B. Current implementation phases (approved scope preserved)

| ID | Phase | Scope (unchanged) | Added dependency / change | Acceptance (exit) | Type |
|---|---|---|---|---|---|
| B0 | **Phase 0** | Decisions and contracts | Close open decisions (doc 07 §6). Envelope done; CI skeleton moved to A6; shipment schemas moved to Phase 5 with the shipment design | Plan approval recorded | Blocker |
| B1 | **Phase 1** | Platform foundation | — | Implemented, tested | done |
| B2 | **2a, 2b** | Item master, inventory core | — | Implemented, tested | done |
| B3 | **2c-1** | Procurement lite, goods receipt | — | Receive against PO with lots/serials; ledger reconciles | **Implemented** (needs the A1 retrofit items for fingerprint and replay) |
| B4 | **2c-2** | Pallets, putaway, labels | Idempotency header used (F-2) | Pallets, putaway tasks and label payloads exist; label print log | **Implemented**; **B4c** below fixes the SSCC default |
| B4b | **2c-3** | Internal transfer, stock count (the rest of the Phase 2 warehouse exit) | **Implemented on `main`** (`V27__transfers_and_stock_counts.sql`, `TransferService`/`Controller`, four-eyes `StockCountService`/`Controller` posting via `InventoryPostingService`, `pms-web` `/warehouse/transfers` & `/warehouse/counts`; A4 approval facade migration tracked under A4) | Transfer and count post through the posting service; idempotency and isolation tests; ledger reconciles | **Implemented on `main`** (`*IT` await Docker) |
| B4c | **2c-2 follow-up** | `PalletCodeStrategy`, required SSCC prefix config (F-1), GS1 decision H-1 | **Implemented on `main`** (`V28__pallet_code_strategy.sql`, `PalletCodeStrategy` with `INTERNAL` default `PAL-<FAC>-<yyMM>-<seq>`, hardcoded `0614141` sample prefix removed + fail-fast under `SSCC18`, legacy SSCC preservation in `PalletService.resolveLabelFormat`, mobile & IT alignment; `121/121` unit tests pass) | No default prefix; `INTERNAL` strategy default; existing pallet codes unchanged | **Implemented on `main`** (`*IT` await Docker) |
| B5 | **2d-shell** | Login, scan, lookup, offline queue | Implemented (`pms-mobile`) | `flutter analyze`/`test` pass (`58/58`); run on a device | Implemented & tested on `main` |
| B6 | **2d-flows** | Receive, putaway, transfer, count, label print, offline | **Implemented on `main`** (`ReceiveScreen`, `PutawayScreen` + SSCC labels, `TransferScreen`, `StockCountScreen`, `ApprovalsScreen`, `EncryptedCommandStore` (A7), `Edit & resend` conflict resolution; `69/69` tests + `0` analyzer issues; physical device check remains) | Exit of doc 05 Phase 2: offline-tolerant warehouse work; U7 scenario | Implemented on `main` (device check remains) |
| B7 | **Phase 3** | BOM, routing, work orders, execution, trace | **Phase 3a–3e implemented on `main`:** reservations, expiry/quarantine guard, `serial_policy` output & serial/lot/pallet trace, mobile WO/trace/downtime/station/notifications, shift & downtime data, Station mode (mobile & web kiosk), advisory-locked reorder/expiry jobs, factory-scoped notifications. Remaining outside Phase 3 scope: A4 migration of BOM/routing approvals, A6 CI, A7 mobile encrypted queue, and physical device verification | Produce an FG lot from RM lots with trace; downtime and shift data captured; expired lots cannot be issued | Implemented & tested on `main` |
| B8 | **Phase 4** | Quality and costing | **Phase 4a–4e implemented on `main`:** Quality Core, NCR/Rework/Supplier Return/Recall, Mobile QC, Costing Foundation, and Actual Production Costing & Variance (`V18`–`V21`, web & mobile QC flows, web costing & variance UI; backend unit 95 + web 270 + mobile 54 pass; `*IT` compiled, awaiting Docker Desktop) | Incoming quarantine until QC pass; WO cost reported with variance & published | Implemented & unit/web/mobile-tested on `main` (`*IT` await Docker) |
| B9 | **Phase 5** | **Phase 5a–5d implemented on `main`:** Dispatch (`5a`), production planning & scheduling (`5b`), operational reports & OEE-lite (`5c`), pilot hardening, backup/restore-drill scripts & runbooks (`5d`) | Technical build complete (`V22`–`V25`); operational pilot readiness set C execution (live factory data, restore drill sign-off, external pen test, UAT) proceeds at deployment | Production-ready PMS for a standalone manufacturer | Implemented on `main` (`*IT` await Docker; set C at deployment) |
| B10 | **Phase 6** | **Phase 6a–6d implemented on `main`:** Contracts & PMS integration (`6a`), SMS inbound shipments/linking/mobile (`6b`), SMS cost snapshots/margin analytics/price approval (`6c`), cross-system contract, replay & chaos verification (`6d`) | Automated build, contract & chaos tests complete (`PMS` 115/115, `SMS` 269/269, `sms-web` + `workerapp-mobile` green); Docker `*IT`, live two-app staging drill (`integration-verify-drill`) & external pen-test execute at staging deployment | End-to-end two-app contract, replay & restore verification | Implemented on `main` (staging drill at deployment) |

### C. Pilot readiness (must be complete before the pilot dataset is loaded)

| ID | Item | Phase | Pri | Depends on | Scope | Acceptance | Type |
|---|---|---|---|---|---|---|---|
| C1 | **Import framework + templates** (doc 12 §2) | 4–5 | P1 | A1, A4 | `import_job`, templates for masters | Rehearsal import of real pilot files with preview, errors, history | **Blocker** |
| C2 | **Hardware validation** (doc 13 §6–7) | 3–5 | P1 | H-1..H-6; test set approved in principle (O-7a); **quotation and spending cap agreed (P-6)** | Small test set (doc 13 §7) tested in the factory; **no fleet purchase before sign-off** | Signed test record | **Blocker** |
| C3a | **Internal security validation** (doc 11 §4.3) | before UAT | P1 | A8, B9 hardening | Authorization matrix incl. cross-location **and cross-legal-entity**, escalation tests, ZAP baseline, RLS/service isolation proven independently | No open high/critical internal finding | **Blocker** |
| C3b | **External penetration test** (decision O-7b: **mandatory before UAT**) | before UAT start | P1 | C3a, supplier booked (P-5, book ≥ 6 weeks ahead), feature-complete release candidate on staging | Independent test of API, web, mobile and Supabase configuration (scope and schedule: doc 11 §4.6); fixes and retest included | No open high/critical finding; report archived; **UAT cannot start before this passes** | **Blocker** |
| C4 | **Opening stock** (doc 12 §3) | 5 | P1 | A1, A4, C1 | `inv.opening_balance`, tie-out, lock | Tie-out signed, reconcile zero | **Blocker** |
| C5 | **UAT** (doc 12 §4) | 5 | P1 | B6–B9, C1–C4, **C3b** | Scenarios U1–U10 by factory users | Sign-off sheet, no sev 1–2 open; pen test passed (C3b) | **Blocker** |
| C6 | **Recovery testing** (doc 11 §2) | 5 | P1 | A6 | Restore drill into staging, reconcile | RPO/RTO met, recorded | **Blocker** |
| C7 | **Cutover and go-live plan rehearsal** (doc 12 §4.4–4.6) | 5 | P1 | C1–C6 | Two rehearsals, go/no-go criteria | Go/no-go passed | **Blocker** |
| C8 | Performance load test (doc 11 §1) | 5 | P1 | B6, A6 | k6/Gatling posting + mobile drain | Targets met in staging | **Blocker** |
| C9 | Training and hypercare (doc 12 §4.2, 4.6) | 5 | P1 | C5 | Role-based training, support rota | Competence check passed | **Blocker** |
| C10 | **Interim intercompany shipment export** (decision O-2; doc 12 §7) | 5 | P1 | B9 shipment document, A1, `SHIPMENT_EXPORT` permission | CSV and Excel export, async for large files, audited; price/reference columns reserved and empty | 10 000 lines under 30 s; CSV equals Excel; out-of-scope rows never returned | Blocker only if intercompany transfers occur in the pilot; otherwise enhancement |
| C11 | **Device management evaluation** (P-4; doc 13 §8) | before final pilot acceptance | P1 | C2 results | Evaluate requirements and options; **vendor selection and procurement deferred**; record the outcome in an ADR | Decision recorded; compensating controls in doc 11 §4.5 retired or kept by decision | **Blocker** for rollout beyond the test set and for final pilot acceptance |

### D. Future capabilities (documented, not scheduled; no commitment)

| ID | Capability | Why deferred | Earliest sensible time |
|---|---|---|---|
| D1 | Advanced MRP and demand-driven planning | Needs stable inventory, BOM, planning data | After pilot (7+) |
| D2 | Finance and accounting; tax and invoicing; intercompany settlement; transfer valuation | Outside current scope (A5) | Separate scoping with finance |
| D3 | Advanced OEE analytics (loss trees, MTBF, targets) | Basic data capture first (doc 10 §4) | After 3 months of data |
| D4 | Advanced scheduling and capacity planning | Needs MRP and shift data | 7+ |
| D5 | Machine maintenance | Not needed for pilot | 7+ |
| D6 | Workflow capabilities beyond approvals (escalation, delegation, general engine) | YAGNI (doc 09) | When requested by a real case |
| D7 | Table partitioning / archiving | Only on the measured triggers in doc 11 §1.2 | When triggered |
| D8 | Email/push channels beyond in-app, fixed scanners at dock doors, replenishment auto-PO | Need provider and process decisions | After pilot |
| D9 | Directory service, separate staff IdP | ADR-003/012 keep it a config change | If admin burden grows |

## 5. Dependency order (critical path)

```
A5 docs ─┬─► A1 idempotency ─► A2 API std ─► B4b 2c-3 ─► B6 2d-flows ─┐
         ├─► A6 CI/CD ───────────────────────────────────────────────┤
         ├─► A4 approvals (extract + migrate) ─► B7 Phase 3 remainder ─► B8 Phase 4 ───┼─► B9 Phase 5 ─► C1..C9 ─► pilot
         ├─► A8 RLS spike ──────────────────────────────────────────┤
         └─► H-1..H-7 decisions ─► C2 hardware ─────────────────────┘                    │
                                                                                          ▼
                                                                          B10 Phase 6 (optional)
```
A1, A2, A5, A6 can start now in parallel; 2d-shell is independent and already built.

## 6. Resolved inconsistency: where shipments belong
Doc 04's 2b note said shipments, putaway, transfers and counts "move to slice 2c". Doc 05 puts dispatch and `shipment` documents in Phase 5. **Resolution:** *internal* putaway, transfer and count belong to **2c2**. **Shipments** (`inv.shipment*`, `ship_to_party`, loading verification, dispatch documents, `transfer_type`) belong to **Phase 5**, because they depend on finished goods, QC release and the legal-entity governance. The 2b note in doc 04 is corrected accordingly. `IN_TRANSIT_OUT` as an inventory class already exists (2b) and stays reserved for Phase 5/6.

## 7. What can proceed independently of the pending pilot inputs (O-3, P-1 to P-5)

Pending: the pilot factory and its three items (O-3), the registered legal name (P-1), the finance owner (P-2), the device-management product (P-4) and the penetration-test supplier (P-5). Everything below is **generic platform work**: it uses synthetic data, normal master data and configuration, and contains no pilot-specific code.

**Can start now (no dependency on O-3)**

| Activity | Roadmap item | Why it is independent |
|---|---|---|
| Idempotency standard, adjustments retrofit, tests | A1 | Pure platform rule |
| API standards (error codes, pagination, correlation id, version header) | A2 | Pure platform rule |
| CI/CD foundation, contract schema validation, secret scan, staging skeleton | A6, A3 | Infrastructure |
| Shared approval foundation: extract from the existing implementations, migrate behind facades | A4 | Generic; default policy is one non-requester approver (O-5) |
| Encrypted mobile queue | A7 | Technical |
| RLS spike and independent isolation tests | A8, C3a | Uses synthetic factories |
| 2c-3 internal transfer and stock count; `PalletCodeStrategy` and the SSCC prefix fix (B4b, B4c) | B4b, B4c | Label **content** uses configurable templates; GS1 is not needed (H-1) |
| 2d-flows screens (receive, putaway, transfer, count) with offline conflict handling | B6 | Built against 2c APIs with test data |
| Notification module (in-app), approval and dead-letter notifications | doc 10 §1 | Generic |
| Expiry and reorder jobs, issue guard | doc 10 §2 | Item-level configuration only |
| Shift calendar and downtime data model, Station mode skeleton | B7 | Generic schema and screens |
| Import framework (generic engine, preview, errors, history) and opening balance document | C1, C4 | Templates are generic; **real files** wait for the pilot |
| Idempotent, scope-checked shipment export design and query | C10 | Spec fixed in doc 12 §7 |
| Performance load-test harness and thresholds on synthetic volumes | C8 | Uses the assumed volumes in doc 11 until real ones arrive |
| Hardware test set specification and ordering (small set only) | C2 | Approved by O-7; model choice can use the categories in doc 13 |
| Penetration-test preparation: scope, supplier shortlist from the approved vendor list, quotation request, booking (doc 11 §4.6) | C3b | Needs only the planned date |
| Documentation (runbooks, API docs, training outline) | A5 | Generic |
| Legal entity configuration: one entity, code `TATA`, display name marked unconfirmed | O-1 | Data entry, not design |

**Waits for O-3 (pilot inputs)**

| Activity | Needs from the pilot |
|---|---|
| Final label **content, sizes and wording** | Existing barcodes, what must appear on pallet and lot labels |
| Real item master, BOMs, routings, bins, workstations, shifts | The three items, process, layout |
| Real approval thresholds beyond the default | Business limits |
| Import rehearsal with the factory's real files; opening stock | Legacy data and count sheets |
| UAT scripts with the factory's real scenarios and data | Process and people |
| Wi-Fi survey, network and printer placement | Layout, coverage |
| Final load-test volumes | Real transaction volumes (replace the doc 11 assumptions) |
| Training materials and quick cards in final wording | Roles and process |
| Role and scope grants of real users | People list |

**Waits for other pending items (see doc 07 §6.5 for the exact dependency map):** the first intercompany transaction in the pilot waits for an assigned finance owner (P-2); printing a legal name on external or intercompany documents waits for verification (P-1); rollout beyond the test set and final pilot acceptance wait for the device-management evaluation (P-4); UAT waits for the external penetration test (P-5, preparation can start now); ordering hardware waits for a quotation and an agreed spending cap (P-6). **None of these blocks unrelated development.**
