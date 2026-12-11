# 05 — Implementation Roadmap, Base-Code Preparation & Risks (Phases 4–5)

> Status: Draft for approval · Date: 2026-12-11
> Nothing in this document has been implemented. No application code or SMS file was changed while preparing these docs.

## 1. Roadmap principles

- Foundations first (identity, scope, ledger), then workflows that exercise them.
- Every phase ends with a usable, tested slice and updated docs/ADRs.
- PMS is standalone through Phase 5; integration is Phase 6 and optional.
- No big-bang: each phase is independently releasable behind roles/permissions.
- Definition of done everywhere: migration + Testcontainers tests, **scope-isolation negative tests**, audit entries for important documents, OpenAPI updated, no SMS references.

## 2. Phases

### Phase 0 — Decisions & contracts (≈1–2 weeks)
- Approve docs 01–05; finalize ADRs 001–011.
- Decide: Supabase staff/customer pool separation (recommend yes, schedule separately); monorepo layout; SSCC/GS1 company prefix source; label printer models; label formats.
- Draft `contracts/` skeleton: event envelope schema, shipment event schemas (draft only).
- Create the PMS repo folders with README/CI skeletons — **no features**.
- *Exit:* signed-off architecture, backlog of Phase 1 stories.

### Phase 1 — PMS platform foundation (≈4–6 weeks)
- `pms-backend` scaffold (Spring Boot 4.1/Java 21, Flyway, Testcontainers, springdoc), `pms-postgres` compose, CI.
- Identity: JWT validation (iss/aud/principal_type), `iam` tables, staff profile, invite/bind flow, role/permission seed.
- Org: organization, factory, warehouse, bin, workstation CRUD.
- Scope guard (`ScopeContext`, `ScopedSpec`, `@scope.can`), ArchUnit rules, negative-test harness.
- Audit log, error contract, numbering (Postgres sequences), outbox/inbox tables + dormant worker.
- `pms-web` shell (fork SMS shell), login, admin: factories, staff, roles, scopes.
- *Exit:* two factories, two staff, scope isolation proven by tests; PMS deploys alone.

### Phase 2 — Item master & warehouse core (≈6–8 weeks)
- Items, categories, UoM + conversions, per-factory activation.
- Inventory ledger/balance/posting service with idempotency; lots; pallets + SSCC; bins.
- Procurement lite: supplier, PO, goods receipt → inbound posting; putaway; internal transfer; adjustment (with approval); stock count.
- Decide RLS for `inv.*`.
- `pms-mobile` v0: login, scan, receive, putaway, transfer, count; offline queue with `command_id`; label print.
- *Exit:* a warehouse can receive, put away, move and count materials on mobile, fully offline-tolerant; ledger reconciles to balances.

### Phase 3 — BOM, routing & production execution (≈8–10 weeks)
- BOM + versions + approval; routing + versions; workstation assignment.
- Work orders (plan → release with BOM/routing snapshot), reservations, material issue/return, consumption, output, scrap, status history.
- Mobile: work order lookup, start/complete, consume, output, defects; WIP/FG postings; genealogy trace query.
- *Exit:* produce a finished-good lot from raw-material lots end to end with traceability.

### Phase 4 — Quality & costing (≈6–8 weeks)
- Inspection plans/checklists, incoming/in-process/final inspections, defects, photos, NCR/rework; QC drives lot status.
- Costing: moving-average material cost, labor/machine/overhead rates, WO cost summary and variance.
- Mobile QC flows with photo attachments (object storage).
- *Exit:* incoming materials quarantined until QC pass; WO cost reported.

### Phase 5 — Dispatch, reporting & pilot (≈6 weeks)
- Finished-goods staging, pallet building, loading verification, dispatch documents, `shipment` documents to generic ship-to parties (customers/warehouses) — still no SMS.
- Reporting: inventory valuation, WIP, OEE-lite, yield/scrap, QC trends, on-time WO; exports.
- Production planning (manual plan → WO), basic scheduling views.
- Hardening: performance, backups, runbook, monitoring, pilot at one factory.
- *Exit:* production-ready PMS for a standalone manufacturer.

### Phase 6 — Optional SMS ⇄ PMS integration (≈6–8 weeks, can overlap Phase 5 hardening)
- Finalize `contracts/` v1 (shipment dispatched/received/reconciled).
- PMS: `integration` module (partner config, delivery worker, sync APIs, reconciliation job/UI).
- SMS (separate PR series, additive only): `integration` package (outbox, inbox, partner config), `pms_product_link`, `pms_location_link`, `inbound_shipment` receipt flow (incl. lot/quantity receipt path or unit-expansion), reconciliation UI; mobile receipt screen in worker app.
- Contract tests on both sides, chaos tests (duplicate, delayed, out-of-order, dead-letter, partner down).
- *Exit:* factory dispatch → store receipt → reconciliation, with idempotency and full audit; both systems still function if the other is disabled.

### Phase 7+ — Advanced (backlog, no commitment)
MRP and demand-driven planning (incl. `sms.sales_demand.published`), capacity planning and advanced scheduling, machine maintenance, labor planning, subcontracting, by-product/scrap costing, GL export, SMS production requests, optional directory service (ADR-003 revisit).

## 3. Cross-cutting tracks (parallel, small)

| Track | Item |
|---|---|
| Security | Separate Supabase staff/customer pools; secret rotation; mobile device policy; penetration test before pilot |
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

### Tier 2 — Integration phase (Phase 6), additive only
SMS outbox/inbox + integration config; product/location link tables; inbound shipment receipt; lot/quantity receipt path. All in a new package and new Flyway migrations (V47+), feature-flagged, off by default.

### Tier 3 — Not recommended
Splitting Fleet/E-commerce from `core-backend`; sharing a library with PMS day one; introducing an API gateway or broker.

### Immediate low-risk repo preparation (proposed for your approval; docs/scaffold only)
1. Commit `docs/architecture/*` (this set).
2. Add `contracts/README.md` with the contract rules (no schemas yet).
3. Add `pms-*` folder placeholders **only when Phase 1 starts**.

## 5. Risk register

| # | Risk | Impact | Mitigation |
|---|---|---|---|
| R1 | Scope isolation implemented inconsistently in PMS | Data leak across factories | Data-layer guard, ArchUnit, mandatory negative tests, optional RLS on `inv` |
| R2 | Product-link complexity (N:M, UoM ratios) grows unmanaged | Wrong receipts | Quarantine unmapped lines, approvals, audit, contract tests, start with simple 1:N |
| R3 | SMS serialized model cannot receive bulk factory goods | Blocks Phase 6 | Decide serial vs lot vs unit-expansion in Phase 0; scheduled SMS change |
| R4 | Duplicate events double-post stock | Inventory corruption | Inbox + ledger natural-key unique constraint + command ids |
| R5 | Offline mobile conflicts (stock changed while offline) | Rejected ops, operator frustration | Server-authoritative, explicit conflict UX, idempotent queue, short offline windows for stock-affecting ops |
| R6 | Two admin consoles for staff | Admin overhead, orphan access | Clear offboarding checklist, Supabase-level disable, optional "staff changed" event, revisit directory (ADR-003) |
| R7 | Shared Supabase pool for customers & staff | Token misuse | principal_type + local profile; separate pools |
| R8 | Scope creep toward "full ERP" | Delay | Phase gates; backlog for Phase 7+ |
| R9 | Duplicate foundation code drifts between systems | Inconsistent behavior | Copy-then-extract rule (ADR-006); common error contract documented |
| R10 | Costing wrong due to ledger/cost timing | Bad margins | Cost ledger keyed to movement ids; variance reports; accountant review in pilot |
| R11 | Existing docs overstate maturity (outbox, V-count) | Misplanned work | This assessment documents actual state; fix `about_project.md` |
| R12 | Label/scanner hardware variance | Mobile rework | Hardware abstraction; pilot device list in Phase 0 |

## 6. Open questions for the product owner

1. Staff/customer Supabase pool separation — approve as a parallel security task?
2. Factory → store goods: serial-tracked, lot-tracked, or both? (Drives SMS receipt change.)
3. Is a transfer price/internal invoice required for factory → store shipments (accounting H.*)?
4. Label standard: GS1 (SSCC/GS1-128) acceptable? Printer models?
5. Which factory is the pilot, and what are the first 3 materials/products?
6. Languages for PMS (SMS has i18n) and currencies/tax needs.
7. Preferred cloud/object storage for photos and documents (Supabase Storage as in SMS?).
