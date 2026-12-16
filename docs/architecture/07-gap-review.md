# 07 — Gap Assessment, Decision Register and Document Reconciliation

> Status: **Proposed — for review.** Date: 2026-12-12. Each finding in the gap review was **verified against the repository**, and **re-verified against `main` at commit `5eb0a9b`** after the code base moved ahead (2c-1, 2c-2 and Phase 3a–3c-2 were merged while this review was written; see doc 14 §2 for the current status and §2.1 for the new findings F-1 to F-6). Where the code already addresses a finding, the evidence is given and only the remaining gap is designed. New designs are in docs 08–14; no feature code was written in this change.
> Change types: **ADR** architectural decision · **DOC** documentation only · **DB** schema · **BE** backend · **FE/MOB** web/mobile · **CFG** deployment/configuration.

## 1. Verdict summary

| Verdict | Count | Findings |
|---|---|---|
| Partly addressed already (evidence given; only the remainder is designed) | 5 | G1, G3, G5, G13, G15 |
| Confirmed gap, now designed | 15 | G2, G4, G6–G12, G14, G16, G17, G19–G21 |
| Needs reconciliation only (no new design) | 1 | G18 |
| Document inconsistencies fixed in this change | 6 | D1–D6 (§3) |

## 2. Gap assessment

| # | Finding | Current state (verified) | Impact | Proposed resolution | Type | Design |
|---|---|---|---|---|---|---|
| G1 | **Idempotency not standard** | Ledger has a natural-key guard (2b). On `main` the `Idempotency-Key` header is used by goods receipt, PO, pallets, putaway and work-order execution; stock-changing calls reject a missing key (400). **Adjustments (2b) still ignore the key**, including `approve`, which posts stock. `wo/Idempotency.java` duplicates `platform/idempotency/Idempotency.java`. No full-payload fingerprint, no stored-response replay, no retention. Mobile sends the header; the adjustments endpoint ignores it | Double documents on retry; approve is not replay-safe | One canonical header, `(operation, key)` scope, full-payload fingerprint, stored-response replay, 90-day retention, one shared service, central table for non-document operations, retrofit adjustments, endpoint inventory | ADR, DB, BE | 08 §1 |
| G2 | **No shared approval infrastructure** | Hand-written approval in adjustments, purchase orders, **BOM versions and routing versions** (merged), and approval references in work orders. Each repeats four-eyes, history and status handling | Duplicate logic, inconsistent rules; a sixth copy comes with every approval-bearing document | `approval` module: policy, request, step, decision, history; thresholds; **extract the common lifecycle from the existing code and migrate module by module behind facades**; freeze new one-off approval code | ADR, DB, BE, FE | 09 |
| G3 | **Event/contract foundations incomplete** | `contracts/` has a README only; **no CI exists**. Outbox, inbox, dispatcher exist (dormant), retry schedule and `DEAD` status exist; no delivery-log use, no replay tool, no envelope | Phase 6 cannot start; promised Phase 0 items missing | Envelope schema created; naming, versioning, retry, dead-letter, replay rules; shipment schemas re-scoped to Phase 5; CI validation in A6 | ADR, DOC | 08 §3, `contracts/events/` |
| G4 | **Notifications missing** | None (no module, no tables) | Operators miss approvals, shortages, expiry, dead letters | `notification` module, in-app first, separate from business transactions, dedup/throttle, preferences | ADR, DB, BE, FE/MOB | 10 §1 |
| G5 | **Reorder/expiry not acted on** | `reorder_point`, `safety_stock`, lot `expires_at`, `EXPIRED` status exist; **no scheduled job**, no issue guard; the only `@Scheduled` task is the outbox dispatcher | Stockouts, expired stock usable | Available-stock evaluation, replenishment signal (suggestion only), daily expiry job that changes **status only**, issue guard with audited override | ADR, DB, BE | 10 §2 |
| G6 | **Returns and recall** | Serial/lot tables and trace design exist; NCR has a return disposition; no return documents, no recall | A recall cannot be run without redesign | Supplier return, customer/store return documents, recall model on top of unchanged genealogy; foundation checklist for Phase 3 | DB, BE (future) | 10 §3 |
| G7 | **OEE data missing** | Workstation capacity and WO operation minutes exist; **no shift, downtime or ideal-cycle data**; OEE-lite promised in Phase 5 | A misleading OEE number | Shift calendar, downtime events and categories, ideal cycle time; formulas; "insufficient data" guard; capture in Phase 3, report in Phase 5 | DB, BE, FE/MOB | 10 §4 |
| G8 | **Shop-floor terminals** | Only phone flows planned; `pms-web` exists | Operators cannot work at shared stations | Station mode in `pms-web` (no separate app), station device and badge login, session lock; mobile tablet where offline is needed | ADR, FE, CFG | 10 §5 |
| G9 | **Hardware and barcodes** | Open decision. **2c-2 implemented SSCC-18 as the only pallet-code generator with a default prefix `0614141`** (looks like a GS1 sample prefix, to verify); doc 04 had assumed SSCC | Look-alike SSCC numbers on real pallets; labels and 2c-3 blocked by the open GS1 decision | Internal identifiers now, GS1-ready strategy (S-3); `PalletCodeStrategy`, no default prefix; categories, defaults, selection criteria, validation plan | ADR, BE, CFG | 13, 14 B4c |
| G10 | **No measurable NFRs** | No targets, no load test, no partitioning plan | Cannot declare readiness | Initial targets, indexing, retention, archiving, partition triggers (not now) | DOC, CFG | 11 §1 |
| G11 | **Backup/DR** | No numbers, no drill | Unknown recovery | RPO 5 min, RTO 4 h (pilot), PITR, quarterly drill, owners | DOC, CFG | 11 §2 |
| G12 | **Environments and release** | No CI/CD, no staging definition, no mobile release policy or minimum version | Unsafe releases | dev / staging / prod, secrets, migrations, rollback, approval, mobile minimum version and force upgrade | DOC, CFG | 11 §3 |
| G13 | **Security validation timing** | ADR-017: RLS deferred, "revisit before pilot"; pen test "before pilot"; isolation matrix exists for item and inventory | Late discovery of isolation flaws | RLS **spike** earlier (2c tail), independent service-only and RLS-only tests, pen test **before data load**, threat model, legal-entity tests, incident runbook, audit retention | ADR, DOC, BE | 11 §4 |
| G14 | **API standards missing** | Bare arrays, **no pagination**; `ApiError` has no `code`, `correlationId` or field errors; no rate limit; `/api/v1` prefix and CORS allow-list exist | Inconsistent modules, hard mobile conflict handling | Pagination via headers (non-breaking), sorting, error body additions, correlation id, versioning, 426 | ADR, BE | 08 §2 |
| G15 | **Mobile conflict handling** | Shell has PENDING/SENDING/DONE/REJECTED, shows the server message, never drops silently, backs off, stops on 401. Missing: needs-action state, dependency blocking, machine codes, encrypted queue | Operator confusion, lost trust | Four operator states, conflict codes, dependency blocking, manual resolution, local history, server reconciliation | ADR, MOB, BE | 08 §4 |
| G16 | **Go-live and data migration** | No import, no opening-stock concept, no UAT or cutover plan | Pilot stalls on data | Import framework, opening balance document, UAT scenarios, cutover/rollback/go-no-go | DB, BE, FE, DOC | 12 |
| G17 | **Pilot inputs unknown** | Open decisions in doc 05 §6 | Cannot size or test | Structured input request (doc 12 §5); nothing invented | DOC | 12 §5 |
| G18 | **Legal entity and deployment assumptions** | Architecture already settled (ADR-015, doc 02 §8): Organization, Legal Entity and Operating Location are distinct; entity list is configuration | Not a design gap | Reconciled in §4; no architecture change | DOC | §4 |
| G19 | **Phase naming and status confusion** | Titles "Phase 1–5" in docs 01–05 clash with delivery Phases 0–7; progress notes inside the roadmap | Misreading of maturity | Titles renamed to "Step n"; status vocabulary | DOC | 14 §1 |
| G20 | **Dependencies not explicit** | The roadmap is a phase list | Wrong ordering risk | Dependency table, critical path, A/B/C/D split | DOC | 14 |
| G21 | **Code base moved ahead of the docs** | While this review ran, 2c-1, 2c-2 and Phase 3a–3c-2 were merged; another agent added ADR-018 (manufacturing cost ownership) and edited docs 03–06 | Stale status, ADR number clash (resolved: this review's ADRs are now 019 to 022), approval and idempotency drift | Status rewritten from the code (doc 14 §2), new findings F-1 to F-6, ADRs renumbered, branch rebased onto `main` | DOC | 14 §2 |

(G1–G21 cover sections 1–8 of the review request plus the code drift found afterwards. G18 records that the legal-entity topic needed reconciliation only.)

## 3. Document reconciliation done in this change

| # | Issue | Resolution |
|---|---|---|
| D1 | README said no PMS application code exists | Rewritten with the verified implementation status |
| D2 | Doc 04 (2b note) placed shipments in 2c; doc 05 in Phase 5 | **Phase 5.** Doc 04 note corrected; doc 14 §6 records the decision |
| D3 | Titles "Phase 1–5" vs delivery Phases 0–7 | Titles of 01–06 renamed to "Step n"; "Phase" means delivery phase only |
| D4 | `contracts/` only a README | Envelope schema added; README states what is done and what is re-scoped |
| D5 | Phase 0 envelope and CI deliverables incomplete | Envelope done; CI skeleton moved to roadmap item A6; shipment schemas moved to Phase 5 with the reason (doc 08 §3.1) |
| D6 | Progress notes inside roadmap text | Status now lives in doc 14 §2 with evidence; doc 05 phase list points to doc 14 |

Rule for future changes: a status line on every document using the vocabulary in doc 14 §1; "Implemented" only with a merged commit and passing tests; update doc 14 §2 whenever a branch merges; update the README table when a document is added.

## 4. Legal entity, organization and deployment assumptions (reconciled)

Settled and unchanged (doc 02 §8, ADR-015, doc 06 D4): Organization, Legal Entity and Operating Location are separate; one organization has 1..n legal entities; every store and factory belongs to exactly one entity; an entity may own many; SMS owns store operations and store inventory; PMS owns factory operations and factory inventory; each system works alone; integration is optional. **The actual entity list is deployment configuration, not an architecture question.** Tax, invoicing, accounting postings and intercompany accounting settlement stay out of scope. The opening-stock `unit_value` is an operational reference only and the return and recall documents carry no accounting meaning. No partial finance subsystem is introduced by docs 08–14 (no price, tax, journal or invoice field is added anywhere).

Remaining deployment decisions (inputs, not design): legal-entity set and codes; who does intercompany finance follow-up; PMS languages; photo and attachment storage; label and printer configuration; pilot factory and first materials. All appear in §6.

## 5. Consistency checklist (checked when this change was written)

- [x] Every phase name in docs 01–06 refers to a delivery phase or was renamed to "Step".
- [x] Shipment placement identical in docs 04, 05 and 14 (Phase 5).
- [x] Idempotency: one header (`Idempotency-Key`), same text in 04 §1, 02 ADR-019, 08 §1, 14 A1.
- [x] Mobile `command_id` equals the `Idempotency-Key` header (08 §1.2); the mobile cleanup (drop the unused body field) is listed in 08 §1.6 item 5.
- [x] No document introduces price, tax, invoice or accounting posting.
- [x] The 12 preserved decisions are listed in doc 14 §3 and not contradicted.
- [x] Every table proposed has an owner module and is **designed, not built**.

## 6. Decision register (status 2026-12-12)

Five kinds of entry, kept apart on purpose:

| Kind | Meaning | Section |
|---|---|---|
| **Confirmed decision** | Decided by the product owner; build on it | 6.1 |
| **Approved provisional default** | Approved to build on now; changed only by a new ADR if evidence (for example pilot data) contradicts it | 6.2 |
| **Deferred business decision** | Business fact or choice not available yet; interim rule stated | 6.3 |
| **Mandatory prerequisite** | A gate that must be passed before UAT, pilot or go-live | 6.4 |
| **Independent work** | Development that does not wait for any of the above | 6.5 |

Principle: **unrelated development is never blocked by a pending business decision.** Every outstanding item below lists exactly what depends on it (6.5).

### 6.1 Confirmed decisions

| # | Decision | Date | Effect |
|---|---|---|---|
| O-1 | **One default legal entity**, provisional short code `TATA`; all initial factories and stores belong to it. The multi-entity architecture (ADR-015) stays. The **registered legal name is not assumed** (see P-1) | 2026-12-12 | Seed data; entity list is configuration |
| O-2 | **Interim intercompany solution: shipment export in CSV and Excel**; a dedicated intercompany finance workflow is future | 2026-12-12 | Doc 12 §7, roadmap C10 |
| O-4 | PMS screens and labels in **Indonesian and English**; i18n from the start | 2026-12-12 | Web, mobile, label templates |
| O-5 | Approvals start with **one approver who is not the requester**; amount/quantity steps are added after pilot data | 2026-12-12 | Doc 09 default policy |
| O-6 | Audit, ledger and photos kept for the **life of the system, minimum 7 years** (confirm with legal when available) | 2026-12-12 | Doc 11 §1.2, §4.3 |
| O-7a | **Small hardware test set approved in principle.** Purchase needs a quotation and an agreed spending cap (P-6) | 2026-12-12 | Doc 13 §6–7 |
| O-7b | **External penetration test is mandatory before UAT** (not optional, not after UAT) | 2026-12-12 | Doc 11 §4.3, §4.6; roadmap C3b |
| O-7c | **No hardware purchase for all factories before pilot validation** | 2026-12-12 | Doc 13 §6 |
| O-8 | **RPO 5 min, RTO 4 h** for the pilot | 2026-12-12 | Doc 11 §2 |
| T-1 | All technical defaults S-1 to S-12 approved and kept unchanged | 2026-12-12 | 6.2 |
| T-2 | The **RLS spike must validate real access isolation and security boundaries**, not only that RLS works | 2026-12-12 | Doc 11 §4.2, roadmap A8 |

### 6.2 Approved provisional defaults (S-1 to S-12): rationale and how consistency is enforced

Approved by the product owner on 2026-12-12 and kept unchanged. "Provisional" means: they hold until real pilot evidence shows a problem, and then change only through a new ADR, never silently in code.

| # | Default | Rationale | How implementation stays consistent |
|---|---|---|---|
| S-1 | `Idempotency-Key` header; document columns plus a central table for other operations (doc 08 §1) | One standard HTTP mechanism for web, mobile and partners; already used in 2c1; no extra body field; the central table covers operations without a document | PR checklist item "idempotency class declared"; shared `IdempotencyService`; contract test class applied to every endpoint in the doc 08 §1.4 inventory; ArchUnit rule that every `POST` handler declares its class |
| S-2 | `page`/`size` + `X-Total-Count`; keyset for ledger and audit (doc 08 §2) | Bodies stay bare arrays, so web and mobile do not break; keyset keeps large append-only lists fast | Default and maximum page size in one shared helper; test that no list endpoint returns more than the maximum; unbounded list = defect in review |
| S-3 | Internal identifiers now, GS1-ready via a pluggable pallet-code strategy (doc 13 §1). **Implementation gap:** 2c-2 shipped SSCC-only with a default prefix (doc 14 F-1, roadmap B4c) | GS1 needs a registered company prefix; unregistered SSCC-like numbers can collide with real ones; no external partner requires it yet | Only `PalletCodeStrategy` generates pallet codes (config chooses `INTERNAL` or `SSCC18`); no code builds a pallet code any other way |
| S-4 | Code 128 for handheld codes, QR/Data Matrix for dense labels; ZPL-capable 4-inch direct thermal plus thermal transfer (doc 13 §4) | Code 128 reads on every scanner; 2D fits small labels; ZPL is widely supported; two printer types cover short-life and durable labels | Versioned label templates in one repository; snapshot tests render each template; each print writes `inv.label_print_log` |
| S-5 | Station mode inside `pms-web` (tablet plus scanner), no separate station app (doc 10 §5) | Reuses backend and business logic; a second app doubles maintenance | No new front-end project; Station mode is a route group with its own layout and permission checks; same API only |
| S-6 | Notifications: in-app first; push for CRITICAL from Phase 3; email later (doc 10 §1) | No provider cost or secret needed at the start; delivery is separate from business transactions | Notifications are written after commit; test that a failing channel never rolls back a business transaction; recipients resolved from roles and scope only |
| S-7 | Expiry changes **status only**; write-off is a separate approved movement (doc 10 §2) | Expiry and physical stock are different facts; silent quantity changes would break the ledger | The expiry job has no ledger write (test); issue guard lives in `InventoryPostingService`; override needs `INV_EXPIRED_OVERRIDE` plus reason and is audited |
| S-8 | No partitioning now; archive only on measured triggers (doc 11 §1.2) | Premature complexity; no volume data yet | Ledger size, vacuum time and posting p95 are monitored with alert thresholds from doc 11; crossing one opens a design task |
| S-9 | dev / staging / production, manual production approval (doc 11 §3) | Standard separation; no production data in lower environments | CI pipeline gates deploys; staging uses synthetic or masked data; production deploy needs the release-owner approval step |
| S-10 | Supabase Storage for photos and attachments, unless company policy objects (docs 10, 11) | SMS already uses it; one fewer service to run | All attachment access goes through one `AttachmentStore` interface with short-lived signed URLs; no direct bucket access from clients |
| S-11 | RLS spike **now, before Phase 4 adds cost schemas** (Phase 3 `wo.*` already exists), then a go/no-go decision (doc 11 §4.2) | Defence in depth is valuable but costs complexity; the decision should rest on evidence | The spike acceptance list in doc 11 §4.2 is the exit criterion; the decision is recorded as an ADR |
| S-12 | Station login with badge plus PIN mapped to a staff profile (doc 10 §5) | Fast identification at shared stations without sharing credentials; audit still names the person | `staff_badge` maps to one profile; PIN stored hashed with lockout; the station device itself holds no permissions |

**Consistency mechanism (applies to all twelve):** each default has a line in the pull-request template; the checks above run in CI where they can be automated (ArchUnit, contract tests); the tech lead reviews adherence before each phase exit; any deviation needs an ADR. The defaults are re-read at pilot start with real volumes in hand.

### 6.3 Deferred business decisions

| # | Item | Status and interim rule | Owner | Depends on it (blocked) | Not blocked |
|---|---|---|---|---|---|
| **O-3 / P-3** | **Pilot factory and the first three items** | Pending business confirmation. **No factory name or product master data is invented.** Recommended composition: one frequently used raw material, one component, one manufactured finished product (doc 12 §5.1). Configuration stays flexible | Product owner | Final label content and sizes; real item, BOM, routing, bin and workstation data; import rehearsal; opening stock; UAT scripts; Wi-Fi survey; real load volumes; training wording; real approval thresholds | All generic platform work in 6.5 |
| **P-1** | **Registered legal entity name** | Pending verification. Entity code `TATA` stays provisional. **The unverified name must not be used in external or intercompany documents.** Design: `legal_entity.name_verified` (default false); until true, documents and exports show the code and the text "name not verified" | Company / legal | Printing a legal name on dispatch documents, shipment exports and any intercompany or external document | Everything else; entity setup with code `TATA` |
| **P-2** | **Finance owner for intercompany follow-up** | Unassigned. Interim: shipment export (doc 12 §7). **Rule: if intercompany transfers occur during the pilot, a finance owner must be assigned before the first such transaction.** Future: a dedicated intercompany finance workflow | Finance | The first intercompany transaction in the pilot (gate); a future finance workflow | Building the export, shipments, all same-entity flows |
| **P-4** | **Device management (MDM) vendor and procurement** | **Vendor selection and procurement deferred.** Requirements and options are evaluated before **final pilot acceptance** (doc 13 §8). Compensating controls apply meanwhile (doc 11 §4.5) | IT / security | Rollout beyond the test set; real data on more than a handful of devices; final pilot acceptance | App development, encrypted queue, test-set validation |
| **P-6** | **Hardware purchase: quotation and spending cap** | Test set approved in principle. Recommended list and indicative cost are in doc 13 §7; **ordering needs a quotation and an agreed cap** | Product owner / procurement | Ordering hardware; the start of hardware validation C2 | All software work (uses emulators and borrowed devices) |

### 6.4 Mandatory prerequisites for pilot and UAT

| # | Prerequisite | Gate (must be done before) | Depends on | Status | Doc |
|---|---|---|---|---|---|
| M-1 | **External penetration test completed; all high and critical findings fixed and retested** | **UAT start** | Supplier chosen and booked (**P-5**), feature-complete release candidate on staging, internal validation M-2 | Not started. Preparation (scope, supplier options, schedule) in doc 11 §4.6 | 11, 14 C3b |
| M-2 | Internal security validation including the RLS spike results | The external test | A8, C3a | Not started | 11 §4.2–4.3 |
| M-3 | **Finance owner assigned** | The first intercompany transaction in the pilot | P-2 | Open (only if the pilot has intercompany transfers) | 12 §4.5 |
| M-4 | **Legal entity name verified** | The first external or intercompany document | P-1 | Open | 12 §7 |
| M-5 | **MDM requirements and options evaluated** (vendor selection may still wait) | **Final pilot acceptance** | P-4 | Open | 13 §8, 14 C11 |
| M-6 | **Hardware validation signed** in the real factory | Any fleet purchase; UAT on real devices | P-6 quotation and cap, pilot factory (P-3) | Open | 13 §6–7, 14 C2 |
| M-7 | **Pilot items confirmed** | Import rehearsal, final labels, UAT scripts | P-3 | Open | 12 §5 |
| M-8 | Encrypted mobile queue | Any real stock data on a device | A7 | **Implemented on `main`** (`EncryptedCommandStore`, `SecureQueueKeyStore`; device smoke check deferred) | 11 §4.4 |
| M-9 | Idempotency on every stock-affecting endpoint | 2d-flows on real devices | A1 | **Implemented on `main`** (`V30`, `IdempotencyService`, `AdjustmentController` retrofit, full-payload fingerprints; `*IT` await Docker) | 08 §1 |
| M-10 | Backup restore drill passed | Go-live | CI/CD, staging | Not started | 11 §2 |
| M-11 | Opening stock tied out; go/no-go criteria met | Go-live | C1, C4 | Not started | 12 §3, §4.5 |
| M-12 | **No pallet label with an SSCC leaves the factory unless the company prefix is a registered GS1 prefix**; otherwise the `INTERNAL` strategy is used | The first pallet label printed for real use | B4c, decision H-1 | **Implemented on `main`** (`V28`, `PalletCodeStrategy` `INTERNAL` default, fail-fast under `SSCC18` without registered prefix) | 13 §1, 14 B4c |

Order that follows from these gates: A8/C3a internal validation → feature-complete release candidate → **external penetration test (M-1)** → fixes and retest → **UAT** → go/no-go → go-live. A feature added after the external test triggers a targeted retest of that area.

### 6.5 What can proceed independently, and what each outstanding item blocks

The full list of independent activities is in doc 14 §7. By outstanding item:

| Outstanding item | Blocks (only these) | Does **not** block |
|---|---|---|
| O-3 / P-3 pilot items | Real master data and BOMs, final label content, import rehearsal, opening stock, UAT scripts, Wi-Fi survey, real load volumes | A1, A2, A3, A4, A6, A7, A8, B4 (2c2 core), B6 (2d-flows), notifications, expiry and reorder jobs, shift/downtime schema, import and opening-balance engines, load-test harness |
| P-1 legal name | Legal name on external or intercompany documents | Shipment logic, export logic (uses the code), all internal flows |
| P-2 finance owner | First intercompany pilot transaction | Shipment export build, same-entity shipments, everything else |
| P-4 MDM | Rollout beyond the test set, final pilot acceptance | App features, encrypted queue, test-set validation |
| P-5 penetration test supplier | UAT start (not before the test is done) | All development; internal validation; test preparation (scope, accounts, documentation) |
| P-6 hardware quotation and cap | Ordering the test set | All software; C2 can be planned |

## 7. Change classification

| Type | Items |
|---|---|
| **Architectural decision** | ADR-019 idempotency (revised), ADR-020 approval foundation, ADR-021 notifications, ADR-022 shop-floor terminals (Station mode), phase and status vocabulary, shipments in Phase 5, internal-first label identifiers, RLS spike earlier |
| **Documentation-only** | Docs 07–14, README, renamed titles, doc 04/05 corrections, `contracts/README.md` |
| **Database/schema (proposed, not built)** | `platform.idempotency_key`, `approval.*`, `notif.*`, `inv.replenishment_signal`, `inv.opening_balance*`, `platform.import_*`, `proc.supplier_return*`, `inv.return_receipt*`, `qc.recall*`, `org.shift*`, `wo.downtime_*`, `org.station_device`, `iam.staff_badge`, `inv.label_print_log` |
| **Backend implementation (future)** | `IdempotencyService`, adjustments retrofit, error codes, pagination headers, approval service, expiry and reorder jobs, notification service, import jobs, opening balance posting, correlation filter |
| **Frontend/mobile implementation (future)** | Approval inbox, notification bell, Station mode, import UI, opening-stock UI, encrypted queue, conflict screens, device-intent scanning, label print |
| **Deployment/configuration** | CI/CD, staging, secrets, backups and PITR, proxy rate limits, MDM, printers, Wi-Fi survey, monitoring |
| **Built in this change** | `contracts/events/envelope.schema.json` (specification only) |
