# 12 — Go-live, Data Migration and Pilot Readiness Plan

> Status: **Designed — awaiting approval.** No imports, opening-balance documents or cutover tooling exist today (the only bulk-style flow is hand entry through the web admin pages). Date: 2026-12-12. This plan is required **before Phase 5 starts**; its building blocks are scheduled in doc 14.
> Change types: **DOC** · **DB** · **BE** · **FE** · **CFG**. Accounting postings and tax are out of scope; any "value" below is an operational data field only.

## 1. Principles
1. Data enters through **the same posting and validation code** as normal operation; no direct SQL loads into `inv.*`.
2. Every imported or opening record is traceable to an **import job** or an **opening balance document** and its author.
3. Rehearse twice on staging with the factory's real files before the real cutover.
4. Nothing is invented: missing information is listed as an input request to the factory (§6), not guessed.

## 2. Master data import **[DB][BE][FE]**

### 2.1 Capability
A generic **import job** framework: upload a template file → **validate and preview** (nothing written) → review errors → **commit** (single transaction per file or per batch, documented) → history. Used for: UoM and conversions, item categories, items (products, SKUs, raw materials, packaging), suppliers, item–supplier links, warehouses and bins, workstations, BOMs and BOM versions (loaded as DRAFT then approved normally), routings, staff and role/scope assignments (profiles created in PMS; the Supabase **bind/invite** step remains explicit, doc 02 §6, never auto-matched by email).

```
platform.import_job(id, type, template_version, file_name, file_sha256, status[UPLOADED|VALIDATED|FAILED_VALIDATION|COMMITTING|COMMITTED|CANCELLED],
                    row_count, error_count, created_by, created_at, committed_at, command_id UNIQUE)
platform.import_row(id, job_id→, row_no, status[OK|ERROR|WARNING|DUPLICATE], natural_key, message, raw jsonb)
```

### 2.2 Rules
| Topic | Rule |
|---|---|
| Template versioning | Each template carries `type` and `template_version`; the server rejects an unknown or retired version with the supported list; templates are downloadable from the UI and stored in the repo under `docs/templates/` |
| Validation | Schema (types, lengths, enums), referential (UoM exists, parent category exists), business (codes unique, base UoM immutable, BOM cycle check, scope) |
| Duplicate detection | By natural key (item code case-insensitive, supplier code, bin code per warehouse); in the file and against existing data; policy per job: `SKIP`, `UPDATE_DRAFT_ONLY`, or `ERROR` (default `ERROR`); masters already referenced by transactions are never overwritten silently |
| Error reporting | Row-level report downloadable (CSV) with row number, column, code, message; warnings do not block commit; errors do |
| Preview | Shows counts (create/update/skip/error) and the first rows; commit is a separate, explicit, idempotent action (`Idempotency-Key`) |
| History | Job list with file hash, who, when, counts, link to created records; immutable |
| Authorization | `IMPORT_MANAGE` at ORG scope for global masters; factory-scoped types (warehouses, bins, workstations) need the same permission at the factory scope; commit audited |
| Size | Up to 20 000 rows per file; larger files are split |

## 3. Opening stock **[DB][BE]**

### 3.1 Document
Opening stock is **not** a receipt. It is an authorised **opening balance document**, so audit, reports and reconciliation can always separate "stock that existed at cutover" from "stock bought after".

```
inv.opening_balance(id, no, factory_id, warehouse_id, status[DRAFT|SUBMITTED|APPROVED|POSTED|CANCELLED],
                    as_of_date, source_note /*e.g. physical count sheet reference*/, prepared_by, approved_by, command_id UNIQUE)
inv.opening_balance_line(id, doc_id→, item_id, bin_id NULL, inventory_class[RAW|WIP|FG|PACKAGING|REJECTED|SCRAP],
                         lot_no NULL, manufactured_at NULL, expires_at NULL, supplier_lot_no NULL, qty, uom, pallet_ref NULL,
                         status_on_hand[AVAILABLE|QUARANTINE],
                         unit_value NULL /*operational reference only, never posted anywhere (A5)*/)
inv.opening_balance_serial(line_id→, serial_no)
```
- Posting calls `InventoryPostingService` with `movement_kind = OPENING_BALANCE` (new reserved kind), `source_doc_type = OPENING_BALANCE`, idempotent. Lots are created with the supplied lot number, dates and origin `OPENING`; serial units are created for serial-tracked items (count must equal quantity).
- Approval via the shared foundation (doc 09), four-eyes, threshold optional.
- A **per-warehouse "opening locked"** flag prevents a second opening document after go-live except by a permissioned, audited exception.
- Valid for: raw material, finished goods, WIP (with the work-order reference as free text; WIP genealogy before go-live is not reconstructed), packaging, quarantine and rejected stock.
- Loaded by import (CSV template) **or** by mobile count entry; both feed the same document.

### 3.2 Verification
1. Physical count sheets signed by the warehouse supervisor, frozen at the cutover time.
2. Import → opening balance document in DRAFT → system **tie-out report** (count of lines/quantity by item and bin vs the signed sheet totals) → approval → POST.
3. After posting: `/stock/reconcile` shows zero mismatches; spot count of at least 5% of bins (or all high-value items) by two people; differences become a normal adjustment with reason `OPENING_CORRECTION` while the opening lock is still open.

## 4. UAT, training and cutover

### 4.1 UAT scenarios (real end-to-end, including offline)
| # | Scenario | Includes |
|---|---|---|
| U1 | Purchase to stock | PO create/approve → receive on mobile (lot, expiry, pallet) → quarantine → incoming QC → release |
| U2 | Putaway and internal transfer | Scan pallet and bin, move between warehouses, ledger and balances agree |
| U3 | Stock count and adjustment | Cycle count, variance, approval by a different person |
| U4 | Production | Work order release, reservation, issue, consumption, output to FG lot, scrap, trace back to raw-material lots |
| U5 | QC | In-process and final inspection with photo, failure puts lot on hold, NCR disposition |
| U6 | Dispatch | Pallet building, loading verification, shipment, in-transit stock, receipt confirmation |
| U7 | **Offline mobile** | Airplane-mode receive, putaway, count; reconnect; a deliberately conflicting command shows "Rejected" with reason and is never silently lost; double-tap and retry produce one document (idempotency) |
| U8 | Security | A Factory B user cannot see Factory A data; approver cannot approve own document; deactivated staff is blocked |
| U9 | Expiry and reorder | Expired lot cannot be issued; low-stock notification appears |
| U10 | Recovery | Restore drill into staging, reconcile |

**Acceptance criteria:** all scenarios executed by factory users (not developers) with scripted data; no open defect of severity 1 or 2; severity 3 defects have an agreed fix date; reconciliation shows zero mismatches; every U7 step passes; performance targets in doc 11 met in staging; a sign-off sheet per scenario by the business owner.

### 4.2 Training
Role-based sessions (warehouse operator, production operator, QC inspector, planner, factory manager, admin), a one-page quick card per role in the local language(s) (doc 07 O-4), a practice environment with synthetic data, and train-the-trainer for floor supervisors. Competence check before a user gets production permissions.

### 4.3 Cutover checklist (outline)
1. T-14 d: freeze master data changes; final import rehearsal passes. 2. T-7 d: devices enrolled, labels printed and tested, users bound to Supabase, training done. 3. T-2 d: backup drill proof; go/no-go meeting 1. 4. T-0: stop legacy transactions; physical count; opening balance prepared, approved, posted; tie-out signed; open the system. 5. T+1 h: smoke test of one receipt, one transfer, one issue. 6. Hypercare.

### 4.4 Rollback plan
Before the first real production transaction: restore to the pre-opening point-in-time backup, revert to the legacy process (paper/ERP/Excel kept running in parallel for the first week). After real transactions exist, rollback is not possible; corrections go forward by documents (adjustment/reversal). The point of no return is declared explicitly in the go/no-go.

### 4.5 Go/no-go criteria
UAT sign-off; backup drill passed within 30 days; **external penetration test passed before UAT** with no open high or critical findings (doc 11 §4.6); devices and printers validated in the real factory (doc 13); **device-management requirements and options evaluated** (doc 13 §8, P-4); opening stock tied out; support rota staffed; rollback owner named; legal-entity and role configuration reviewed by the product owner. **Conditional gates:** if intercompany transfers occur in the pilot, a **finance owner is assigned before the first such transaction** (P-2); no external or intercompany document is issued while the legal entity name is unverified (P-1).

### 4.6 Post-go-live support
Two weeks hypercare: on-site or on-call developer, daily stand-up with the factory, daily reconciliation check, defect triage within 4 working hours for severity 1, issue log, weekly review of performance and slow queries, weekly backup verification.

## 5. Pilot factory — information needed from you (inputs, not assumptions)

| Area | What we need | Used for |
|---|---|---|
| Identity | Factory name and code, legal entity it belongs to, address, time zone | `org.factory`, `legal_entity` |
| Materials | The first 3 raw materials/products: code, name, UoM, tracking (lot, serial, both, none), shelf life, supplier, typical purchase and usage volume | Items, UAT data |
| BOMs | BOM (components, quantities, scrap %) for the first finished good(s), who approves them | BOM import |
| Process | Production steps and the order they occur, where QC happens, what is recorded at each step | Routing, work-order flow |
| Layout | Warehouses/zones, bin naming scheme, number of bins, receiving and dispatch areas | Bins import, labels |
| Workstations | List, capacity, shifts and break pattern, planned downtime categories | Workstations, shift calendar |
| People | Operators, supervisors, QC, planner; who does what; who may approve what and above which amount/quantity | Roles, approval policies |
| Labels | Existing barcodes on materials, what must appear on a pallet/lot label, label size preference | Doc 13 |
| Hardware and network | Wi-Fi coverage map, dead zones, power, existing devices/printers, shared PCs, MDM in use | Doc 13, offline design |
| Volumes | Receipts/day, issues/day, orders/day, peak shift, number of SKUs and lots | Doc 11 targets |
| Legacy | Current system or sheets, export samples, stock count method | Import templates |
| Languages | Languages needed on screens, labels and quick cards | i18n |

### 5.1 Recommended pilot composition (selection guidance, not a selection)

No factory or product has been chosen (O-3 is pending) and none is assumed. The pilot should exercise every main path, so pick **three items** with these roles:

| Role | Why it is in the pilot | Choose one that is | Paths it exercises |
|---|---|---|---|
| **One frequently used raw material** | Highest transaction volume, shows real receiving, putaway, issue and count load | Bought from an external supplier, used by the chosen finished product, received often, preferably lot-tracked (with expiry if the factory has such materials) | PO, receipt, lot, quarantine/QC, putaway, issue, count, reorder signal, expiry |
| **One component material** | Proves BOM depth beyond one level and different handling | A purchased or semi-finished component with its own UoM and, ideally, a UoM conversion (for example CTN to PCS) | UoM conversion, BOM line, substitution or scrap %, pallets |
| **One manufactured finished product** | Proves production, traceability and dispatch | A product the factory really makes, with a short BOM using the two items above, one or two routing steps and a QC check; lot-tracked, serial-tracked only if the business needs it | Work order, consumption, output, FG lot, genealogy trace, dispatch |

Keep the **pilot configuration flexible**: the three items live in normal master data and import templates (no pilot-specific code, no hard-coded codes); adding a fourth item or a second factory must be a data change only. Selection criteria for the factory: stable process, a supervisor willing to sponsor, workable Wi-Fi in receiving and production, a manageable number of SKUs, low external risk if something goes wrong, and an existing manual process that can run in parallel for the first week.

## 6. Dependencies and scheduling
Import framework and opening balance → needed **before UAT** (Phase 5 prerequisite, roadmap C1/C2); approval foundation (doc 09), idempotency (doc 08) and label decision (doc 13) are prerequisites of this plan; the pilot input sheet (§5) is requested **now** because it shapes Phase 2c labels and Phase 3 routing.

## 7. Interim intercompany shipment export (decision O-2) **[BE][FE][DOC]**

**Why:** finance follow-up of transfers between legal entities is deferred (no owner yet, no valuation or settlement in the current phase, A5). Until a dedicated finance workflow exists, finance gets the facts as a file. **When:** with the shipment document in Phase 5 (shipments do not exist before then, doc 14 §6). **Not:** a finance subsystem; it adds no price, tax, invoice or journal data.

| Topic | Design |
|---|---|
| Formats | **CSV** (UTF-8 with BOM, comma, ISO dates) and **Excel (.xlsx)**, same columns, one row per shipment line |
| Content (columns) | Sending legal entity, receiving legal entity, `transfer_type`, factory, destination (store or ship-to party), shipment reference (number), line number, SKU / item code, item description, quantity, UoM, lot number, serial count or serial list reference, pallet code, **shipment (dispatch) date**, **receipt date**, **status** (for example DISPATCHED, RECEIVED, DISCREPANCY), received quantity, variance, **cost / transfer-price reference** (see rule below), correlation id |
| **Cost and transfer-price reference rule** | The export includes the **reference columns** requested (`valuation_ref`, `price_basis_ref`, `price_currency`, `price_amount`) but in the current phase they are **empty by design**: shipments carry no price or value (A5, doc 06 D6) and no valuation exists. They are populated **only if and when** the future valuation layer (doc 04 §10b) exists, through a reference to that layer, so the file format does not change later. Nothing in this export computes or stores a price. Alternatively a user may add a manual reference text on the shipment (free text, "price list or agreement reference"), never an amount |
| Filters | Date range (dispatch or receipt), `transfer_type`, sending and receiving entity, factory, destination, status, SKU; default: last 31 days |
| Authorization | New permission `SHIPMENT_EXPORT` (and `SHIPMENT_VIEW`), evaluated at the scope of each shipment's factory and, for intercompany, at legal-entity scope; out-of-scope rows are never included (same guard as list endpoints) |
| Size and speed | Up to 50 000 lines synchronously (streamed, nothing held in memory); larger requests run as an **async export job** with a download link, expiring after 7 days; row limit and time range limit are configurable |
| Audit | Every export is audited (who, filters, row count, file hash); the file has a header block with generated-at and filters |
| **Legal entity name rule (P-1)** | While an entity's `name_verified` flag is false, the export shows only the entity **code** (for example `TATA`) and the note "legal name not verified"; an unverified name is **never** printed in an external or intercompany document. The flag is set by an administrator once the registered name is confirmed |
| Idempotency | Creating an async export job needs `Idempotency-Key` (doc 08 §1); downloads are read-only |
| Implementation | CSV through a streaming writer; Excel through a streaming xlsx library (`SXSSF`-style, no full-sheet in memory); one query shared by screen, CSV and Excel so numbers always agree; unit tests for column order and for empty price columns |
| Future | The same query becomes the data source of a dedicated intercompany finance workflow (matching, internal charge or invoice); this export stays as the neutral data feed |

Acceptance: export of 10 000 lines in under 30 s on staging; CSV and Excel hold identical data; an out-of-scope user gets no rows (404 for a direct export job id); price columns are empty and documented as reserved.
