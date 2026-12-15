# 05 — Implementation Roadmap, Base-Code Preparation & Risks (Steps 4–5)

> Status: Draft for approval · Date: 2026-12-11
> Nothing in this document has been implemented. No application code or SMS file was changed while preparing these docs.

## 1. Roadmap principles

- Foundations first (identity, scope, ledger), then workflows that exercise them.
- Every phase ends with a usable, tested slice and updated docs/ADRs.
- PMS is standalone through Phase 5; integration is Phase 6 and optional.
- No big-bang: each phase is independently releasable behind roles/permissions.
- Definition of done everywhere: migration + Testcontainers tests, **scope-isolation negative tests**, audit entries for important documents, OpenAPI updated, no SMS references.

## 2. Phases

> **The plan of record is now [14-revised-roadmap.md](14-revised-roadmap.md)** (dependencies, pilot readiness, acceptance criteria, status vocabulary). This section is kept as the original scope description; where they differ, doc 14 wins. Progress notes below are historical: current status is in doc 14 §2.

### Phase 0 — Decisions & contracts (≈1–2 weeks)
- Approve docs 01–05; finalize ADRs 001–011.
- Decided: one Supabase project for now (ADR-002/012); serial + lot + pallet tracking (ADR-013); multiple legal entities (ADR-015); physical transfers only, no valuation/tax/invoicing/postings in this phase (ADR-014).
- Decide: legal-entity structure of the group (which factories/stores belong to which entity); repo layout (decided: `SMS/`, `PMS/`, `contracts/`, `docs/`); SSCC/GS1 company prefix source; label printer models; label formats.
- Draft `contracts/` skeleton: event envelope schema, shipment event schemas (draft only). *(Envelope schema done; shipment schemas re-scoped to Phase 5 and CI validation to roadmap item A6, see doc 08 §3.1.)*
- Create the PMS repo folders with README/CI skeletons — **no features**.
- *Exit:* signed-off architecture, backlog of Phase 1 stories.

### Phase 1 — PMS platform foundation (≈4–6 weeks)
> **Progress (2026-12-11):** slice 1 implemented in `PMS/pms-backend` — scaffold, identity (multi-issuer, principal-type, local profile), scope model and guard, org/legal-entity/factory/warehouse and staff/grant APIs, audit log, architecture tests; 75 tests passing. **Phase 1 is complete** on branch `feat/pms-phase1-completion`: numbering (`{DOC}/{SCOPE}/{MM}/{YYYY}/{NNNN}`), outbox/inbox with a dormant dispatcher, `/me` + staff/roles APIs, CORS, and the `pms-web` shell with login, home and admin pages (factories, staff, grants, roles). Verified: backend 110 tests, web 59 tests, lint and build clean.
- `pms-backend` scaffold (Spring Boot 4.1/Java 21, Flyway, Testcontainers, springdoc), `pms-postgres` compose, CI.
- Identity: multi-issuer JWT validation behind the `AuthenticatedIdentity` adapter (iss/aud/principal_type), `iam` tables keyed by `(issuer, subject)`, staff profile, invite/bind flow, role/permission seed; tests that a valid customer token is rejected.
- Org: organization, **legal entity** (1..n; Organization, Legal Entity and Operating Location kept distinct), factory (each belongs to exactly one legal entity), warehouse, bin, workstation CRUD; `LEGAL_ENTITY` scope type.
- Scope guard (`ScopeContext`, `ScopedSpec`, `@scope.can`), ArchUnit rules, negative-test harness.
- Audit log, error contract, numbering (Postgres sequences), outbox/inbox tables + dormant worker.
- `pms-web` shell (fork SMS shell), login, admin: factories, staff, roles, scopes.
- *Exit:* two factories, two staff, scope isolation proven by tests; PMS deploys alone.

### Phase 2 — Item master & warehouse core (≈6–8 weeks)
> **Slicing:** Phase 2 is delivered in four slices, each with its own plan and review — **2a** item master (done) · **2b** inventory core (bins, lots, serial units, ledger + balances + idempotent posting, adjustments with approval, stock/ledger/adjustment web pages, RLS decision ADR-017) · **2c** pallets (SSCC), procurement lite, receiving, putaway, internal transfer, stock count, labels · **2d** `pms-mobile` v0 (Flutter, offline queue). Plans: `docs/superpowers/plans/2026-12-11-pms-phase2a-item-master.md`, `…-phase2b-inventory-core.md` (**2b complete on `feat/pms-phase2b-inventory-core`**: bins, lots/serials, posting + ledger + balances, queries + reconciliation, adjustments with four-eyes approval, isolation matrix, ADR-017, web stock/ledger/adjustment/bins pages; backend 231 tests, web 131 tests). Pallets moved from 2b to 2c because they serve the receiving/putaway/dispatch workflows. **2c is split further:** **2c-1** suppliers, purchase orders, goods receipts (done on `feat/pms-phase2c1-procurement-receiving`: `docs/superpowers/plans/2026-12-12-pms-phase2c1-procurement-receiving.md`), **2c-2** pallets/SSCC, putaway, labels (done on `feat/pms-phase2c2-pallets-putaway`: `docs/superpowers/plans/2026-12-12-pms-phase2c2-pallets-putaway.md`), **2c-3** internal transfer and stock count.
- Items, categories, UoM + conversions, per-factory activation; **per-item tracking configuration** (serial / lot / both / none, policies).
- Inventory ledger/balance/posting service with idempotency; lots; **serial units** (+ ledger-serial links); pallets/containers + SSCC as a separate logistics concept with their own movement history; bins.
- Procurement lite: supplier, PO, goods receipt → inbound posting; putaway; internal transfer; adjustment (with approval); stock count.
- Decide RLS for `inv.*`.
- `pms-mobile` v0: login, scan, receive, putaway, transfer, count; offline queue with `command_id`; label print.
- *Exit:* a warehouse can receive, put away, move and count materials on mobile, fully offline-tolerant; ledger reconciles to balances.

### Phase 3 — BOM, routing & production execution (≈8–10 weeks)
> **Slicing / progress (2026-12-13):** **Phase 3 is feature-complete and merged on `main`** (from stacked branches `feat/pms-phase3a-bom` through `feat/pms-phase3e4-notifications`):
> - **3a** BOM + versions + approval (`feat/pms-phase3a-bom`, `V10__bom.sql`): backend 264 tests, web 143 tests.
> - **3b** Routing + versions + approval + per-factory workstation assignment (`feat/pms-phase3b-routing`, `V11__routing.sql`): backend 285 tests, web 154 tests.
> - **3c-1** Work orders: create, release with BOM/routing snapshot, hold/resume/cancel, history (`feat/pms-phase3c1-work-orders`, `V12__work_orders.sql`): backend 359 tests, web 209 tests.
> - **3c-2** Issue/return, consumption, scrap, output, completion, genealogy & trace (`feat/pms-phase3c2-wo-execution`, `V13__work_order_execution.sql`): backend 371 tests, web 215 tests.
> - **3c-3** Material reservations (FEFO, auto/on-demand/release, exclusive available stock), expiry/quarantine issue guard + `INV_EXPIRED_OVERRIDE`, `serial_policy` output serials & production lots, serial/lot/pallet trace, `start`, `defects`, doc 08 `ApiError` codes & `X-Total-Count` pagination (`feat/pms-phase3c3-reservations`, `V14__wo_reservations_serials_guards.sql`).
> - **3d** `pms-mobile` work order lookup & scan, start/complete, consume/output/scrap/defects via offline `CommandQueue` (`command_id` = `Idempotency-Key`), genealogy trace screen (`feat/pms-phase3d-mobile-wo`).
> - **3e-1** Shifts, shift calendars, workstation-shift assignments, `ideal_cycle_seconds`, managed downtime categories & idempotent start/stop downtime events across backend, web & mobile (`feat/pms-phase3e1-shift-downtime`, `V15__shift_downtime.sql`).
> - **3e-2** Station mode aggregated endpoint, large-touch offline-capable mobile operator screen, and standalone `/station` web kiosk outside `AppLayout` (`feat/pms-phase3e2-station-mode`).
> - **3e-3** Idempotent Postgres-advisory-locked scheduled expiry & reorder jobs + `platform.job_run_log` + `/api/v1/replenishment-signals` (`feat/pms-phase3e3-reorder-expiry-jobs`, `V16__reorder_expiry_jobs.sql`).
> - **3e-4** Factory-scoped in-app notifications (`LOW_STOCK`, `LOT_EXPIRING`, `LOT_EXPIRED`, `WO_ON_HOLD`, `APPROVAL_WAITING`) across backend, web bell/inbox & mobile bell/inbox (`feat/pms-phase3e4-notifications`, `V17__notifications.sql`).
> - **Cumulative verified counts (`feat/pms-phase3e4-notifications`):** backend **444** tests (unit + ArchUnit + Testcontainers `*IT`), web **249** tests (53 files, lint & build clean), mobile **49** tests (`flutter analyze` clean). Note: BOM/routing approvals await A4 migration, CI (A6) and mobile SQLCipher (A7) remain cross-cutting roadmap tracks, and `pms-mobile` has not been run on a physical Android device yet.
- BOM + versions + approval; routing + versions; workstation assignment.
- Work orders (plan → release with BOM/routing snapshot), reservations, material issue/return, consumption, output, scrap, status history.
- Mobile: work order lookup, start/complete, consume, output, defects; WIP/FG postings; genealogy trace query.
- Serial assignment at output/pack per item `serial_policy`; FG lot creation from production; forward/backward trace includes serials, lots and pallets.
- *Exit:* produce a finished-good lot from raw-material lots end to end with traceability.

### Phase 4 — Quality & costing (≈6–8 weeks)
> **Slicing / progress (2026-12-15):** Phases **2c-3** & **2d-flows** (**complete on `main`**): Internal transfers & four-eyes stock counts (`V27__transfers_and_stock_counts.sql`, `com.pms.inventory`, `pms-web` `/warehouse/transfers` & `/warehouse/counts`) plus `pms-mobile` `/warehouse/{receive,putaway,transfers,counts}`, SSCC pallet labels, and **Edit & resend** offline conflict recovery (plan `docs/superpowers/plans/2026-12-15-pms-phase2c3-2dflows-warehouse-mobile.md`: PMS backend 117/117 + web 68/288 + mobile 58/58). Phase 4 (**complete on `main`**) was delivered in 5 vertical slices: **4a** Quality Core (`V18__quality_core.sql`, plan `docs/superpowers/plans/2026-12-13-pms-phase4a-quality-core.md`) · **4b** NCR, rework requests, supplier returns & recall foundation (`V19__ncr_returns_recall.sql`, plan `docs/superpowers/plans/2026-12-13-pms-phase4b-ncr-returns-recall.md`) · **4c** `pms-mobile` QC flows with photos (plan `docs/superpowers/plans/2026-12-13-pms-phase4c-mobile-qc.md`, `flutter analyze` 0 issues / `flutter test` 54/54 passed) · **4d** Costing foundation (`V20__costing_foundation.sql`, plan `docs/superpowers/plans/2026-12-13-pms-phase4d-costing-foundation.md`) · **4e** Actual production costing & variance (`V21__actual_production_costing.sql`, plan `docs/superpowers/plans/2026-12-13-pms-phase4e-actual-costing.md`). **Phase 5 (complete on `main`)** was delivered in 4 vertical slices: **5a** Dispatch & Shipments (`V22__dispatch_shipments.sql`, plan `docs/superpowers/plans/2026-12-13-pms-phase5a-dispatch-shipments.md`) · **5b** Production Planning & Basic Scheduling (`V23__production_planning.sql`, plan `docs/superpowers/plans/2026-12-13-pms-phase5b-production-planning.md`) · **5c** Operational Reporting, OEE-lite & Exports (`V24__operational_reporting.sql`, plan `docs/superpowers/plans/2026-12-13-pms-phase5c-operational-reporting.md`) · **5d** Pilot Hardening, Backups & Runbooks (`V25__pilot_hardening.sql`, plan `docs/superpowers/plans/2026-12-13-pms-phase5d-pilot-hardening.md`). **Phase 6 (complete on `main`)** (optional SMS ⇄ PMS integration) delivered **6a** Contracts v1 & PMS Integration Module (`V26__integration_module.sql`, plan `docs/superpowers/plans/2026-12-14-pms-phase6a-contracts-and-pms-integration.md`), **6b** SMS Core Inbound Shipments, Linking & Mobile Receipt (`SMS/V47`, plan `docs/superpowers/plans/2026-12-14-sms-phase6b-inbound-shipments-linking-mobile.md`), **6c** SMS Cost Snapshots, Unit Cost-Basis, Opening Cost, Margin Analytics & Price Approval (`SMS/V48`, plan `docs/superpowers/plans/2026-12-15-sms-phase6c-cost-snapshots-margin-analytics.md`), and **6d** Cross-System Contract, Replay & Chaos Verification (plan `docs/superpowers/plans/2026-12-15-phase6d-cross-system-contract-replay-chaos.md`: 8 v1 schemas aligned, two-sided chaos/replay suites + SMS `/api/v1/pms-integration/health`, `PMS/ops/integration-verify-drill.{ps1,sh}`, `docs/runbooks/04-cross-system-integration-and-chaos-drill.md`; PMS backend 117/117 unit tests + SMS backend 269/269 unit tests pass). Roadmap **A4** Shared Approval Foundation (`V29__approval_foundation.sql`, `com.pms.approval`, thin-facade migrations for `ADJUSTMENT`, `PURCHASE_ORDER`, `BOM_VERSION`, `ROUTING_VERSION`, and `STOCK_COUNT`, plus Web & Mobile `/approvals` inbox UIs) is also **implemented on `main`** (plan `docs/superpowers/plans/2026-12-15-pms-a4-shared-approval-foundation.md`). Cross-cutting tracks (A6 CI, A7 mobile encrypted queue, Docker Testcontainers execution, staging live drill & external pen-test, mobile physical-device verification) follow.
- Inspection plans/checklists, incoming/in-process/final inspections, defects, photos, NCR/rework; QC drives lot status.
- Costing (operational production costing only — no accounting postings; ADR-018): approved **labor/machine rates** and **per-factory overhead pools and allocation rules** (bases: labor hours, machine hours, production qty, direct labor cost); **standard cost revisions** with the Draft → Submitted → Approved → Effective → Superseded lifecycle and maker-checker; append-only cost ledger from real consumption; **provisional → FINAL production cost** (FINAL only at WO close with a completeness checklist; waivers need `COST_OVERRIDE`); **post-finalization adjustments** as new versions; variance vs the applicable standard; PMS cost permissions (`COST_*`, doc 04 §10.6) with scope-matrix tests; publish approved standards and FINAL/adjusted costs to the outbox (dormant until Phase 6). Migration removing the legacy `item.standard_cost` placeholder and adding `item.cost_granularity`.
- Mobile QC flows with photo attachments (object storage).
- *Exit:* incoming materials quarantined until QC pass; WO cost reported with variance; a FINAL production cost and an APPROVED standard revision can be published.

### Phase 5 — Dispatch, reporting & pilot (≈6 weeks)
- Finished-goods staging, pallet building, loading verification, dispatch documents, `shipment` documents to generic ship-to parties (customers/warehouses) — still no SMS. Shipments carry `transfer_type` (same-entity / intercompany / external sale, derived from legal entities), legal-entity refs, and serial/lot/pallet references. Intercompany adds a dispatch permission and a receiver entity acknowledgement; physical flow is identical for all types.
- **Not in this phase (A5):** transfer pricing, valuation, settlement, tax, invoices, accounting postings. No price/value columns on shipments.
- Reporting: inventory valuation, WIP, OEE-lite, yield/scrap, QC trends, on-time WO; exports.
- Production planning (manual plan → WO), basic scheduling views.
- Hardening: performance, backups, runbook, monitoring, pilot at one factory.
- *Exit:* production-ready PMS for a standalone manufacturer.

### Phase 6 — Optional SMS ⇄ PMS integration (≈6–8 weeks, can overlap Phase 5 hardening)
- Finalize `contracts/` v1 (shipment dispatched/received/reconciled).
- PMS: `integration` module (partner config, delivery worker, sync APIs, reconciliation job/UI).
- SMS (separate PR series, additive only): `integration` package (outbox, inbox, partner config), `pms_product_link`, `pms_location_link`, `inbound_shipment` receipt flow, reconciliation UI; mobile receipt screen in worker app. Inventory changes (decision A3): **source-trace columns** on `stock_unit` (`external_shipment_id`, `external_shipment_line_id`, `external_pallet_code`, `external_lot_no`, `external_serial_no`); receipt expands each received quantity into **individual stock units** that keep the source lot (20 units of `LOT-202612-001` → 20 units); idempotent unit creation key; `legal_entity` table and `store.legal_entity_id`. **No bulk lot-quantity inventory in SMS.** Schema in doc 03 §4.8.
- **Cost slice (ADR-018, doc 03 §4.9–4.11)**, delivered after the shipment trio: `mfg_cost_snapshot` (+ elements, insert-only), cost events (`standard_revision.published`, `production_finalized`, `correction_published`), digest/pull reconciliation, `stock_unit` trace additions (`external_item_code`, `external_factory_ref`), receipt-line base-UoM fields, unit cost-basis read model with `cost_status` (`KNOWN`/`ESTIMATED`/`PENDING`/`UNKNOWN`), opening-cost entries, insert-only **`margin_record`** with adjustment chain and restatement job, margin threshold policies with bands (plugged into the P0 price-approval case), `purchase_cost_reference`, opening-cost transitions, SMS permissions (`COST_VIEW`, `MARGIN_VIEW`, `COST_MANAGE`, `COST_APPROVE`, `MARGIN_ANALYZE`, `MARGIN_POLICY_MANAGE`, `MARGIN_OVERRIDE`), margin reports for **purchased and manufactured** goods. Manufactured margin is `ESTIMATED` until a FINAL actual exists. Commission (V42) must not read margin data.
- Contract tests on both sides, chaos tests (duplicate, delayed, out-of-order, dead-letter, partner down) — including cost events arriving before/after shipments and version gaps.
- *Exit:* factory dispatch → store receipt → reconciliation, with idempotency and full audit; both systems still function if the other is disabled.

### Phase 7+ — Advanced (backlog, no commitment)
**Future finance layer (not scheduled; separate scoping with finance):** transfer valuation and configurable transfer-pricing rules, settlement (internal charge / intercompany invoice), tax, invoices, accounting postings and ERP/GL integration, optional `valuation` block on dispatch events (design sketch: doc 04 §10b). Also: SMS bulk lot-quantity inventory (a separate, larger SMS enhancement), `PERCENT_OF_RETAIL_PRICE`-style pricing inputs, MRP and demand-driven planning (incl. `sms.sales_demand.published`), capacity planning and advanced scheduling, machine maintenance, labor planning, subcontracting, by-product/scrap costing, GL export, SMS production requests, optional directory service (ADR-003 revisit).

## 3. Cross-cutting tracks (parallel, small)

| Track | Item |
|---|---|
| Security | Customer-token-to-staff-API rejection tests in SMS and PMS; keep identity abstraction (ADR-012) so a separate staff pool/IdP stays a config change; secret rotation; mobile device policy; penetration test before pilot |
| Quality | Contract tests in CI; scope-isolation test suite is a gate; load test of posting service |
| Ops | Per-system pipelines, backups with restore drill, observability (structured logs with `correlation_id`, metrics, dead-letter alerts) |
| Docs | ADR per significant decision; update `about_project.md` to reflect SMS/PMS split and correct the outbox statement |

## 4. Phase 5 deliverable: foundational changes to the existing codebase

I recommend these, classified by risk. **None has been applied.**

### Tier 0 — Required for PMS standalone: nothing in SMS
PMS Phases 1–5 need no change to `core-backend`, `sms-web`, `workerapp-mobile`, Fleet or E-commerce. This is the strongest backward-compatibility guarantee.

### Tier 1 — Low-risk, independent SMS hardening (separate track, not a PMS prerequisite)
| Change | Why | Risk |
|---|---|---|
| Audit all controllers/services for store-scope enforcement; add a central `StoreScopeGuard` and tests | Only 4 files check scope today; closes a security gap regardless of PMS | Low–medium (behavior tightens; needs regression tests) |
| Review CORS wildcard-with-credentials and `permitAll` print route | Defense in depth | Low |
| Correct docs: outbox is not implemented | Avoid false assumptions | None |
| Add `principal_type` claim check to staff chain (needs Supabase config) | Align with ADR-002 | Low |

### Tier 1b — Optional early SMS track: margin on **purchased** goods (no PMS dependency)
Link each `stock_unit` to the purchase receipt item that created it (verify `stock_movement.reference_*` suffices); cost-basis read model with `cost_status`; backfill traceable purchased units as `KNOWN`; opening-cost entries (`UNKNOWN` until entered, never zero); insert-only `margin_record` with adjustment chain; SMS cost/margin permissions with backend enforcement and redaction; legal-entity/store scope on these endpoints (depends on the Tier 1 scope-guard work, C9); margin reports. Residual decisions (ADR-018 §15) are closed.

### Tier 1c — Price-approval foundation (P0, SMS only, **before** any margin-based approval)
Verified: `sales.SalesOrderService` has a price-approval flow, but it triggers only on price deviation, the **client** chooses the workflow code, no inputs are frozen (price list is mutable in place, V7), authority is role-per-step only, and there is no revalidation or override. Build the backend-owned `price_approval_case` (server-resolved workflow, frozen lines, append-only events, requester ≠ approver, revalidation, release gate; the generic `/api/approvals/**` decision path must not bypass it) using the existing deviation trigger; then plug `margin_threshold_policy` bands and cost basis in (A2). See ADR-018 §16, doc 03 §4.11. No PMS dependency.

### Tier 2 — Integration phase (Phase 6), additive only
SMS outbox/inbox + integration config; product/location link tables; inbound shipment receipt; lot/quantity receipt path. All in a new package and new Flyway migrations (V47+), feature-flagged, off by default.

### Tier 3 — Not recommended
Splitting Fleet/E-commerce from `core-backend`; sharing a library with PMS day one; introducing an API gateway or broker.

### Repo preparation (done; path-only, no code changes)
1. `docs/architecture/*` committed.
2. Existing SMS projects moved into `SMS/` (`core-backend`, `sms-web`, `workerapp-mobile`, `ecommerce-web`, `ecommerce-mobile`, compose, `.env.example`, `RUN.md`, `about_project.md`); relative paths between them are unchanged. Verified: `docker compose config` valid, `core-backend` compiles.
3. `PMS/README.md` and `contracts/README.md` placeholders added. `pms-*` project folders are created only when Phase 1 starts.
4. Not verified after the move: full test suites, Flutter builds, web builds. Run them once before relying on the new layout. The repo root folder will be renamed to the company name later (no path inside the repo depends on the root name).

## 5. Risk register

| # | Risk | Impact | Mitigation |
|---|---|---|---|
| R1 | Scope isolation implemented inconsistently in PMS | Data leak across factories | Data-layer guard, ArchUnit, mandatory negative tests, optional RLS on `inv` |
| R2 | Product-link complexity (N:M, UoM ratios) grows unmanaged | Wrong receipts | Quarantine unmapped lines, approvals, audit, contract tests, start with simple 1:N |
| R3 | SMS serialized-unit model cannot express lot-tracked or non-serial goods | Blocks Phase 6 | Decided: serial + lot + pallet supported; SMS gets source-trace fields, lot references and a non-serial path in Phase 6 (assumption A3, doc 06) |
| R4 | Duplicate events double-post stock | Inventory corruption | Inbox + ledger natural-key unique constraint + command ids |
| R5 | Offline mobile conflicts (stock changed while offline) | Rejected ops, operator frustration | Server-authoritative, explicit conflict UX, idempotent queue, short offline windows for stock-affecting ops |
| R6 | Two admin consoles for staff | Admin overhead, orphan access | Clear offboarding checklist, Supabase-level disable, optional "staff changed" event, revisit directory (ADR-003) |
| R7 | Shared Supabase pool for customers & staff (accepted) | Token misuse; shared outage/policy blast radius | Mandatory principal_type + local profile + tests; multi-issuer abstraction so separation is configuration later |
| R13 | Intercompany transfers happen with no system support for valuation/settlement in this phase | Finance handles follow-up manually; inconsistent practice | Documented as out of scope (A5); shipment keeps entity refs + type so finance can report; future layer designed additively |
| R14 | Legal-entity configuration disagrees between PMS and SMS | Wrong transfer type | Entity refs on shipment, `ENTITY_MISMATCH` in reconciliation, override requires permission + reason; shared entity codes governed by admin checklist |
| R15 | Serial/lot data mismatch across systems (missing/duplicate serials) | Stuck receipts | Explicit mismatch table (doc 03 §4.5), quarantine states, audited override |
| R16 | Cost duplicated across systems drifts, or SMS shows a final margin from a provisional standard | Wrong profitability decisions | Insert-only snapshots + content hash; digest reconciliation; margin labelled `finality`; final margin only from FINAL actual; hash mismatch = alert, never overwrite |
| R17 | Cost cannot be joined to units (missing lot/factory/item/UoM in shipment or trace) | Manufactured units stay `UNKNOWN` cost | Shipment contract requires lot, `manufactured_at`, factory, item code, base-UoM qty (doc 03 §4.9); `COST_NOT_FINALIZED`/unmapped reporting |
| R22 | Price approval bypassed (client-chosen workflow, generic approval endpoint) or left stale after price/cost change | Below-margin sales released | P0 foundation: backend-resolved workflow, frozen inputs, delegated decisions, revalidation + release gate (ADR-018 §16) |
| R19 | Cost or margin leaks through an unrelated endpoint, export or shared DTO | Confidential cost exposed to sales staff or customers | Dedicated permissions, DTO/field redaction, per-endpoint matrix tests, storefront exclusion test, thin SMS store scope fixed first (C9) |
| R20 | Historical margin changes silently after a price/discount/cost edit | Inconsistent profitability reports | Insert-only `margin_record` with adjustment chain; as-recorded vs as-adjusted views; triggers forbid UPDATE/DELETE |
| R21 | Unknown/pending cost treated as zero in totals | Overstated margin | CHECK ties amount nullability to `cost_status`; reports total KNOWN/ESTIMATED/PENDING/UNKNOWN separately |
| R18 | Existing `item.standard_cost` placeholder mistaken for the cost master | Two competing standards | Marked superseded (doc 04 §10.5); never published; removed in Phase 4 |
| R8 | Scope creep toward "full ERP" | Delay | Phase gates; backlog for Phase 7+ |
| R9 | Duplicate foundation code drifts between systems | Inconsistent behavior | Copy-then-extract rule (ADR-006); common error contract documented |
| R10 | Costing wrong due to ledger/cost timing | Bad margins | Cost ledger keyed to movement ids; variance reports; accountant review in pilot |
| R11 | Existing docs overstate maturity (outbox, V-count) | Misplanned work | This assessment documents actual state; fix `about_project.md` |
| R12 | Label/scanner hardware variance | Mobile rework | Hardware abstraction; pilot device list in Phase 0 |

## 6. Open questions for the product owner

*Resolved:* Supabase pool (one project for now), tracking (serial + lot + pallet, per SKU), legal-entity structure (multiple supported; each location in exactly one), SMS inventory behavior (discrete units with source lot), financial scope (no tax/invoice/accounting now). See doc 06. *Open:*
1. Legal entities in the initial deployment (one, or more?) and how entity codes are kept consistent between PMS and SMS admin.
2. Who performs finance follow-up of intercompany transfers in the meantime, and what report do they need from shipments (entity, type, items, quantities)?
3. Label standard: GS1 (SSCC/GS1-128) acceptable? Printer models?
4. Which factory is the pilot, and what are the first 3 materials/products?
5. Cost decisions, conflicts and residual decisions are **closed** (ADR-018, 2026-12-12). Small calls awaiting confirmation: ADR-018 §17 (reserved-unit cost first, meaning of "assembled", installment discount treatment, defaults).
6. Languages for PMS (SMS has i18n) and currency needs (no tax in current phase).
7. Preferred cloud/object storage for photos and documents (Supabase Storage as in SMS?).
