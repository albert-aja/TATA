# 04 — PMS Initial Database Design (Phase 3)

> Status: Draft for approval · Date: 2026-12-11
> Scope: logical design to guide the first Flyway migrations. It is a proposal, not final DDL; column lists show the important fields only. All tables also carry `id uuid PK`, `created_at/by`, `updated_at/by` (as `BaseEntity` in SMS) and, for mutable aggregates, `version bigint` (optimistic locking).

## 1. Principles

1. Separate PostgreSQL database, Flyway history `pms`, no reference to SMS objects.
2. **Schema per module**; the owning module is the only writer. FKs only inside a schema and to `org.*` / `item.*` reference data; other cross-module links are id columns validated in the service layer.
3. **Append-only ledgers and immutable versions**: stock ledger, cost ledger, audit, approved BOM versions, event log are never updated or deleted; corrections are reversing entries.
4. **Balances are derived, but materialized in the same transaction** as the ledger insert (`inv.stock_balance`), guarded by non-negative checks and row locks.
5. UUID primary keys, `command_id`/idempotency keys on every mobile-originated command, `correlation_id` on documents.
6. Quantities as `numeric(18,4)`; every quantity has a UoM; base-UoM conversion stored on the ledger row.
7. Soft-deactivate masters (`active`), never delete documents; use status columns + audit.
8. Every scoped document row carries `factory_id` (and `warehouse_id` where relevant) — the column the scope guard filters on.

## 2. Schema ownership map

| Schema | Owner module | Purpose |
|---|---|---|
| `iam` | platform | staff profile, roles, permissions, scope grants |
| `org` | org | organization, factory, warehouse, bin, workstation |
| `item` | item | items, categories, UoM, supplier-item |
| `proc` | procurement | supplier, PO, goods receipt |
| `inv` | inventory | lots, pallets, ledger, balances, reservations, counts, shipment |
| `bom` | bom | BOM + versions + lines |
| `rtg` | routing | routing + versions + operations |
| `wo` | workorder/execution/planning | plan, work orders, requirements, issues, outputs, scrap |
| `qc` | quality | plans, inspections, defects, NCR |
| `cost` | costing | rates, cost ledger, WO cost snapshots |
| ~~`tp`~~ | *(future, not in current phase)* | transfer pricing rules, valuation, settlement — see Appendix §10b |
| `integ` | platform (generic) / integration | outbox, inbox, partner, delivery log, product link mirror |
| `audit` | platform | append-only audit log |

## 3. Organization & factory (`org`, `iam`)

```
org.organization(id, code, name, active)                       -- single row for this group
org.legal_entity(id, organization_id→, code UNIQUE, name, registration_no NULL, active)   -- 1..n (one may be configured initially); classifies transfers; NOT an accounting object in the current phase
org.factory(id, organization_id→, legal_entity_id→, code UNIQUE, name, address, timezone, active)
org.warehouse(id, factory_id→, code, name, type[RAW|WIP|FG|QUARANTINE|SCRAP|PACKAGING|MIXED], active)
org.bin(id, warehouse_id→, code, zone, aisle, rack, level, position, bin_type, capacity_note, active, UNIQUE(warehouse_id, code))
org.workstation(id, factory_id→, code, name, type, capacity_per_hour, active)

iam.staff_profile(id, identity_issuer, auth_subject, UNIQUE(identity_issuer, auth_subject) /*ADR-012; issuer constant today*/, employee_no, full_name, email, status, last_login_at)
iam.permission(code PK, description)
iam.role(id, code UNIQUE, name, system_role bool)
iam.role_permission(role_id, permission_code)
iam.staff_scope_grant(id, staff_profile_id→, role_id→, scope_type[ORG|LEGAL_ENTITY|FACTORY|WAREHOUSE], scope_id,
                      valid_from, valid_to, granted_by, reason, revoked_at)
```
`scope_id` is polymorphic (null for `ORG`); enforced by CHECK and validated by services (no FK to keep one table). Ownership: `org` owns location truth; `iam` owns who may access which location. Authorization checks use `iam` + the `factory_id` already on each scoped row.

## 4. Item & material master (`item`)

```
item.uom(code PK, name, dimension)                                    -- PCS, KG, M, L, CTN, PLT …
item.uom_conversion(item_id nullable, from_uom, to_uom, factor)       -- item-specific or global
item.category(id, code, name, parent_id)
item.item(id, code UNIQUE, name, kind[RAW_MATERIAL|PACKAGING|SEMI_FINISHED|FINISHED_GOOD|CONSUMABLE|BY_PRODUCT],
          category_id→, base_uom→, is_lot_tracked, is_serial_tracked,        -- independent flags: none, lot, serial, or both
          lot_policy jsonb /*expiry required, FEFO/FIFO, lot format*/, serial_policy jsonb /*format/prefix, assign at[OUTPUT|PACK|DISPATCH]*/,
          shelf_life_days, gtin NULL,
          is_purchased, is_manufactured, is_sold_externally, standard_cost NULL, status, attributes jsonb)
item.item_supplier(id, item_id→, supplier_id (proc), supplier_sku, lead_time_days, min_order_qty, preferred)
```
Items are **factory-agnostic masters** (global for the organization), but are *activated per factory* if needed: `item.item_factory(item_id, factory_id, active, default_warehouse_id, reorder_point, safety_stock)`. Global master ≠ global stock: stock lives in `inv`, keyed by warehouse.

Relation to SMS: none in the schema. `FINISHED_GOOD` items optionally carry `gtin` and `external_attributes jsonb` for labels; linking to SMS variants is a Phase 6 concern in `integ.product_link_mirror` (optional).

**Phase 2a decisions (implemented):**
- Items, categories and UoM are **global masters**; only activation (`item_factory`) is factory-scoped. `ITEM_VIEW` at any scope shows the master; `ITEM_MANAGE` at **ORG** scope edits masters, at **factory** scope activates items there. `item_factory.factory_id`/`default_warehouse_id` are plain ids (no FK to `org`), validated through `ScopeCatalog`.
- `code` is stored upper-case, unique case-insensitively, and immutable; `kind` and `base_uom` are immutable; updates use optimistic locking (`version`).
- Conversions: global ones must stay within one dimension; item-specific ones may cross dimensions (e.g. 1 CTN = 12 PCS). Lookup order: same unit, item direct, item inverse, global direct, global inverse; **no multi-hop chains**.
- Tracking flags are editable until the item has ledger entries; slice 2b makes them immutable from the first posting.

## 5. BOM & versioning (`bom`)

```
bom.bom(id, item_id→item.item, code, factory_id NULL, status[ACTIVE|ARCHIVED], current_version_id→)
bom.bom_version(id, bom_id→, version_no, status[DRAFT|IN_REVIEW|APPROVED|SUPERSEDED|RETIRED],
                base_qty, base_uom, effective_from, effective_to, yield_pct, change_note,
                approved_by, approved_at, UNIQUE(bom_id, version_no))
bom.bom_line(id, bom_version_id→, line_no, component_item_id, qty_per_base, uom, scrap_pct,
             issue_method[MANUAL|BACKFLUSH], is_optional, substitute_group, routing_operation_ref)
bom.bom_line_substitute(bom_line_id→, substitute_item_id, ratio, priority)   -- later
```
Rules: versions are **immutable once APPROVED** (trigger + service check); change = new version. Effectivity ranges must not overlap per (bom, factory). Work orders **snapshot** the approved version id (and copy lines into `wo.wo_material_requirement`), so later BOM changes never alter running orders. By-products/co-products modelled as lines with negative/`output` flag in a later iteration. Recursive BOMs (semi-finished) are resolved by planning/MRP; a cycle check runs on approval.

Routing mirrors it: `rtg.routing`, `rtg.routing_version`, `rtg.routing_operation(seq, workstation_type/workstation_id, setup_min, run_min_per_unit, qc_required)`.

## 6. Warehouse, inventory, stock movements, pallets (`inv`)

```
inv.lot(id, item_id, lot_no, supplier_lot_no, manufactured_at, expires_at, origin[RECEIPT|PRODUCTION], status[AVAILABLE|QUARANTINE|REJECTED|EXPIRED],
        source_doc_type, source_doc_id, UNIQUE(item_id, lot_no))
inv.serial_unit(id, item_id, serial_no, lot_id NULL, status[IN_STOCK|RESERVED|ISSUED|CONSUMED|IN_TRANSIT_OUT|DISPATCHED|SCRAPPED|REJECTED],
                warehouse_id NULL, bin_id NULL, pallet_id NULL, source_doc_type, source_doc_id, UNIQUE(item_id, serial_no))   -- only for is_serial_tracked items
inv.pallet(id, code UNIQUE /*SSCC-18*/, warehouse_id, bin_id NULL, status[OPEN|CLOSED|STAGED|LOADED|DISPATCHED|CONSUMED],
           created_for[RECEIPT|PRODUCTION|DISPATCH], label_printed_at, weight_kg, factory_id, container_type NULL[PALLET|CAGE|BOX|CONTAINER], parent_pallet_id NULL)
inv.pallet_content(id, pallet_id→, item_id, lot_id NULL→, qty, uom)           -- serials on a pallet = serial_unit.pallet_id
inv.pallet_movement(id, pallet_id, from_bin, to_bin, shipment_id NULL, at, by, command_id)   -- logistics history, separate from stock ledger
inv.stock_balance(warehouse_id, bin_id, item_id, lot_id, pallet_id NULL, inventory_class, qty_on_hand, qty_reserved,
                  PRIMARY KEY(warehouse_id, coalesce(bin_id), item_id, coalesce(lot_id), coalesce(pallet_id), inventory_class),
                  CHECK(qty_on_hand >= 0), CHECK(qty_reserved <= qty_on_hand))
inv.stock_ledger(id, occurred_at, factory_id, warehouse_id, bin_id, item_id, lot_id, pallet_id,
                 inventory_class[RAW|WIP|FG|REJECTED|SCRAP|PACKAGING|IN_TRANSIT_OUT], movement_kind, qty_delta, uom, qty_delta_base,
                 source_doc_type, source_doc_id, source_line_id, reverses_ledger_id, command_id, correlation_id, user_id,
                 UNIQUE(source_doc_type, source_doc_id, source_line_id, movement_kind))   -- idempotency
inv.stock_ledger_serial(ledger_id→, serial_unit_id→, PRIMARY KEY(ledger_id, serial_unit_id))   -- which serials a movement touched; ledger qty must equal count
inv.reservation(id, factory_id, item_id, lot_id NULL, warehouse_id, qty, status[ACTIVE|PARTIAL|CONSUMED|RELEASED], wo_id, requirement_id, expires_at)
inv.putaway_task(id, warehouse_id, pallet_id, from_bin, to_bin, status, assigned_to)
inv.transfer(id, no, from_warehouse, to_warehouse, status, …) + inv.transfer_line(...)        -- internal only (same factory or factory→factory in PMS)
inv.adjustment(id, no, warehouse_id, reason, status[DRAFT|APPROVED|POSTED], approved_by) + inv.adjustment_line
inv.count_session(id, warehouse_id, type[CYCLE|FULL], status, …) + inv.count_line(bin, item, lot, system_qty, counted_qty, variance, status)
inv.shipment(id, no, factory_id, warehouse_id, ship_to_party_id, transfer_type[INTERNAL_SAME_ENTITY|INTERCOMPANY|EXTERNAL_SALE], transfer_type_overridden_by NULL,
             from_legal_entity_id→, to_legal_entity_ref, status, dispatched_at, carrier_ref, vehicle_ref, correlation_id)
inv.shipment_pallet(id, shipment_id→, pallet_id→)            inv.shipment_line(id, shipment_pallet_id→, item_id, lot_id NULL, qty, uom)
inv.shipment_line_serial(shipment_line_id→, serial_unit_id→)   -- serial_unit.status moves IN_STOCK→IN_TRANSIT_OUT→DISPATCHED
inv.ship_to_party(id, type[CUSTOMER|STORE|WAREHOUSE|OTHER], code, name, address, legal_entity_ref NULL, external_ref, integration_partner_id NULL)
```
- `movement_kind` examples: `RECEIPT, PUTAWAY, TRANSFER_OUT/IN, ISSUE_TO_WO, RETURN_FROM_WO, CONSUME, OUTPUT, SCRAP, REJECT, ADJUST_IN/OUT, COUNT_ADJUST, DISPATCH_OUT, DISPATCH_CONFIRM`.
- Every posting (`InventoryPostingService.post(PostingCommand)`) writes ledger rows and updates `stock_balance` in one TX using `SELECT … FOR UPDATE` on the balance rows (ordered by key to avoid deadlocks). Duplicate command → unique violation mapped to "already posted" (idempotent success).
- **Inventory classes** express your categories (raw, WIP, FG, rejected, scrap, packaging) as an attribute of the ledger/balance, in addition to warehouse type; status moves (e.g. FG→REJECTED) are movements, not edits.
- **Pallets & barcodes:** `pallet.code` is the scannable identity (SSCC-18 generated from a company prefix + sequence). Lot labels encode GTIN+lot (GS1-128). Mobile scans resolve code → pallet → contents. A pallet can be split/merged (movements between pallets) while preserving lot traceability. Barcode print requests are logged (`inv.label_print_log`).
- **Ownership:** only `inventory` writes `inv.*`. Other modules (workorder, quality, procurement) call `InventoryPostingService`; QC "release/quarantine/reject" calls inventory status-move commands.
- **Relation to SMS inventory:** conceptually similar (append-only movements, stocktake sessions) but **different records**: quantity+lot+bin vs serialized units. IN_TRANSIT_OUT class is how dispatched-but-unconfirmed goods stay in PMS custody (doc 03 §4.4).

**Phase 2b decisions (implemented in `V6__inventory_core.sql`):**
- The inventory module is the **only writer** of `inv.*` (`InventoryPostingService`); callers join their own transaction (`MANDATORY`), so a failed business operation rolls back ledger, balances, lots and serials together.
- Balances are kept in the item's **base UoM**; ledger rows keep the entered quantity/UoM plus `qty_delta_base`. `stock_balance` uses nil-UUID `bin_key`/`lot_key` so one primary key covers "no bin"/"no lot".
- Idempotency key `(source_doc_type, source_doc_id, source_line_id, movement_kind)`; duplicates return the original result. Corrections are reversing entries (`reverses_ledger_id`); a reversal cannot be reversed.
- Ledger is append-only (trigger). Reconciliation = sum of ledger per stock key vs balance (`GET /stock/reconcile`).
- Item tracking flags lock once an item has ledger entries (`ItemUsageChecker`). Lots are created on first receipt (shelf life derives expiry); serial removal sets `ADJUSTED_OUT` and a removed serial can be received again.
- Adjustments: DRAFT → SUBMITTED → POSTED/REJECTED/CANCELLED; the approver can never be the submitter; approval posts all lines atomically.
- **Pallets, putaway, transfers, counts and shipments move to slice 2c** (pallets serve those workflows). Row-level security is deferred (ADR-017).

## 7. Procurement (inbound materials) (`proc`)

```
proc.supplier(id, code, name, contact, payment_terms, active)
proc.purchase_order(id, no, factory_id, supplier_id→, status[DRAFT|APPROVED|SENT|PARTIAL|CLOSED|CANCELLED], currency, expected_date, approved_by)
proc.purchase_order_line(id, po_id→, item_id, qty, uom, unit_price, received_qty)
proc.goods_receipt(id, no, factory_id, warehouse_id, po_id NULL, supplier_id, status[DRAFT|INSPECTING|POSTED|REJECTED], received_by, delivery_note_no)
proc.goods_receipt_line(id, receipt_id→, po_line_id NULL, item_id, qty, uom, lot_id, pallet_id, qc_status)
```
Posting a receipt calls inventory (class RAW, or `QUARANTINE` lot status pending incoming QC).

**Phase 2c-1 decisions (implemented in `V8__procurement.sql`):**
- Module `procurement` owns `proc.*`; it posts stock only through `InventoryPostingService` (`RECEIPT`, class RAW or PACKAGING) and reads items through `ItemQuery`/`UomService`. `inventory` and `item` never depend on it (ArchUnit + source-grep tests).
- PO lifecycle `DRAFT → SUBMITTED → APPROVED → PARTIAL → CLOSED` (+ `REJECTED`, `CANCELLED`), approver ≠ submitter. Receipt lifecycle `DRAFT → POSTED | CANCELLED`, no four-eyes. Incoming QC hold (`INSPECTING`, quarantine lots) waits for Phase 4.
- PO progress is tracked in the item **base unit** (`received_base`, with `received_qty` kept for display) so unit rounding can never leave an order permanently open; over-receipt (beyond ordered, no tolerance) is rejected at save and again at post under a row lock on the PO header.
- Invalid documents are refused when saved (the same dry-run validation as posting), not only when posted. A receipt posts all lines atomically in balance-key order.
- **Idempotency-Key** (client-generated UUID in the header, stored as `command_id`): required on stock-changing POSTs (`/goods-receipts/{id}/post`, stored as `post_command_id`), optional on draft creation (`/purchase-orders`, `/goods-receipts`); a repeat returns the original with `duplicate = true`, a reused key for a different request is 409. Suppliers (master data) and PO transitions are exempt. `POST /adjustments` follows in a later change.

## 8. Work orders, reservations, consumption, outputs (`wo`)

```
wo.production_plan(id, factory_id, period_from, period_to, status) + wo.plan_line(item_id, qty, due_date, source[MANUAL|DEMAND])
wo.work_order(id, no, factory_id, item_id, bom_version_id, routing_version_id, planned_qty, uom, status[DRAFT|PLANNED|RELEASED|IN_PROGRESS|ON_HOLD|COMPLETED|CLOSED|CANCELLED],
              planned_start, planned_end, actual_start, actual_end, priority, plan_line_id NULL, parent_wo_id NULL, completed_qty, scrap_qty, correlation_id)
wo.wo_operation(id, wo_id→, seq, routing_operation_id, workstation_id, status, planned_minutes, actual_minutes, started_at, completed_at, assigned_to)
wo.wo_material_requirement(id, wo_id→, component_item_id, required_qty, uom, issue_method, issued_qty, consumed_qty, returned_qty, warehouse_id)
wo.wo_material_issue(id, no, wo_id→, status, issued_by) + wo.wo_material_issue_line(requirement_id, lot_id, pallet_id, qty, ledger_id, command_id)
wo.wo_material_return(...)                           -- same shape
wo.wo_consumption(id, wo_id, requirement_id, lot_id, qty, recorded_at, recorded_by, command_id)
wo.wo_output(id, wo_id→, item_id, qty, uom, lot_id, pallet_id, warehouse_id, quality_status, recorded_by, command_id)
wo.wo_scrap(id, wo_id→, item_id, qty, reason_code, defect_id NULL, command_id)
wo.wo_status_history(id, wo_id, from_status, to_status, at, by, reason)
```
Reservation flow: on RELEASE, planner/system creates `inv.reservation` rows against available lots (FEFO/FIFO policy) — reservation is a soft hold in `stock_balance.qty_reserved`; issue converts it into a ledger movement `ISSUE_TO_WO`; consumption/output/scrap write further ledger rows (RAW→WIP→FG). All via `InventoryPostingService`; `wo` stores its own document rows plus the `ledger_id` for traceability. **Genealogy** (which RM lots went into which FG lot) is derivable from issue/consume + output linked by `wo_id` — a forward/backward trace query is a required capability.

## 9. Quality inspection (`qc`)

```
qc.inspection_plan(id, code, applies_to[INCOMING|IN_PROCESS|FINAL], item_id/category_id, sampling_rule jsonb, version, status)
qc.checklist_item(id, plan_id→, seq, description, check_type[PASS_FAIL|NUMERIC|TEXT|PHOTO], spec_min, spec_max, uom, critical bool)
qc.inspection(id, no, plan_id→, plan_version, type, factory_id, subject_type[RECEIPT_LINE|WO_OPERATION|WO_OUTPUT|PALLET], subject_id, lot_id, status[OPEN|PASSED|FAILED|CONDITIONAL], inspector_id, started_at, completed_at)
qc.inspection_result(id, inspection_id→, checklist_item_id→, value_text, value_numeric, result[PASS|FAIL|NA], note)
qc.defect(id, inspection_id, defect_code_id→, qty, severity, note)    qc.defect_code(id, code, name, category)
qc.attachment(id, owner_type, owner_id, storage_key, content_type, size, sha256, captured_at, captured_by)   -- photos in object storage, not DB
qc.ncr(id, no, inspection_id, disposition[REWORK|SCRAP|USE_AS_IS|RETURN_TO_SUPPLIER], status, approved_by)
qc.rework_request(id, wo_id/lot_id, ncr_id, status, …)
```
QC outcomes **drive** inventory status through service calls (PASS → release lot; FAIL → move to REJECTED/QUARANTINE) — qc never writes `inv.*`.

## 10. Manufacturing costing (`cost`)

```
cost.cost_rate(id, factory_id, rate_type[LABOR|MACHINE|OVERHEAD], workstation_id NULL, rate_per_hour, effective_from, effective_to)
cost.item_cost(id, item_id, factory_id, method[STANDARD|MOVING_AVG], cost_per_base_uom, effective_from, source_doc)
cost.cost_ledger(id, occurred_at, factory_id, item_id, lot_id, movement_ledger_id→inv(id only), qty, unit_cost, amount, cost_element[MATERIAL|LABOR|MACHINE|OVERHEAD|SCRAP], wo_id)   -- append-only
cost.wo_cost_summary(id, wo_id, material, labor, machine, overhead, scrap, total, per_unit, snapshot_at, status[ESTIMATED|ACTUAL|FINAL])
```
Initial costing: **moving average** for materials, rate × actual time for labor/machine, overhead as % or per-hour; WO cost summary on completion; variance vs BOM standard. Costing consumes inventory events (ledger ids) — it does not write inventory. Exports to a future GL are an integration contract, not a table share. This is **operational production costing** (what did this work order cost); it produces no journal entries, tax or invoices in the current phase (A5).

## 10b. Appendix — FUTURE: transfer valuation & settlement (`tp`) — NOT part of the current phase

> **Scope note (A5):** the current phase implements no tax, invoicing, accounting postings, intercompany settlement, or transfer-price data. No `tp` migration is created and shipment tables carry no price/value columns. This section is retained only to show that the future layer can be added **additively** (it references shipments by id and never alters `inv.*`). Treat as a sketch to be re-designed with finance when the capability is scheduled.

Would be owned by a future `transferpricing` module; reads cost via the `costing` service API, reads shipments by id, writes nothing in `inv`.

```
tp.pricing_rule(id, code, method_code, transfer_type NULL, from_legal_entity_id NULL, to_party_scope jsonb /*legal entity/party/store ref*/,
                item_id NULL, category_id NULL, priority, currency, params jsonb, rounding jsonb, approval_required bool,
                valid_from, valid_to, status[DRAFT|ACTIVE|RETIRED], version)         -- versioned; no hard-coded method
tp.valuation(id, shipment_id (id only), version, transfer_type, status[PROPOSED|APPROVED|FROZEN|ADJUSTED], currency, total_value,
             approved_by, frozen_at, reason)                                           -- FROZEN at dispatch; changes = new version
tp.valuation_line(id, valuation_id→, shipment_line_id (id only), item_id, qty, unit_value, method_code, rule_id, rule_version, cost_basis jsonb, computed_at)
tp.settlement(id, shipment_id (id only), valuation_id→ NULL, type[NONE|INTERNAL_CHARGE|INTERCOMPANY_INVOICE|COMMERCIAL_INVOICE],
              status[PLANNED|REQUESTED|CONFIRMED|CANCELLED], amount, currency, external_doc_ref, requested_at, confirmed_at)
```
`method_code` values would resolve to `TransferPricingStrategy` beans (e.g. `NONE, STANDARD_COST, ACTUAL_COST, COST_PLUS_PERCENT, FIXED_PRICE_LIST, MANUAL`); adding a method = new strategy + params schema, no schema change. Valuation and settlement are **separate from the shipment and from stock**: dispatch posting never depends on them (a `NONE` valuation is valid), and settlement status never blocks goods receipt. No GL postings, invoices or tax are produced here; settlement carries references for a future accounting integration.

## 11. Integration & audit (`integ`, `audit`)

```
integ.integration_partner(id, code, type, base_url, enabled, auth_mode, secret_ref, supported_versions, created_by)   -- empty by default
integ.outbox_event(id, event_id UNIQUE, event_type, event_version, aggregate_type, aggregate_id, aggregate_version, correlation_id, partner_id NULL, payload jsonb,
                   status[PENDING|SENT|FAILED|DEAD], attempts, next_attempt_at, last_error, created_at, sent_at)
integ.inbox_event(event_id PK, partner_id, event_type, received_at, status, processed_at, result jsonb)
integ.delivery_log(id, outbox_id→, attempt_no, at, http_status, latency_ms, error, payload_sha256)
integ.product_link_mirror(...)   -- optional, Phase 6
audit.audit_log(id, at, actor_id, actor_device, action, entity_type, entity_id, factory_id, before jsonb, after jsonb, ip, correlation_id)   -- append-only, REVOKE UPDATE/DELETE
```
Outbox/inbox exist from the platform phase but are **dormant** until a partner is enabled.

## 12. Domain data ownership summary

| Domain | Writes | Reads (via service/event only) |
|---|---|---|
| org/iam | org, platform | everyone (scope, location) |
| item | item | bom, wo, inv, proc, qc, cost |
| inventory | inv (only) | wo, qc, cost, reporting (ledger events / query service) |
| bom, routing | bom, rtg | wo, planning, costing |
| work orders / execution | wo | inv (post), qc, cost, reporting |
| quality | qc | wo, inv (commands), reporting |
| costing | cost | reporting |
| integration | integ | — |

## 13. Migration & testing practice (mirrors SMS)

- Flyway versioned migrations `V1__org_iam.sql` … per module group; Testcontainers tests apply the full chain; a `verify_migrations` script and a CI check forbid references to non-PMS objects.
- Invariant tests: ledger idempotency (duplicate command → single posting), non-negative balance under concurrency, BOM version immutability, scope isolation (Factory B cannot see Factory A), outbox atomicity.
- Reporting uses read-only views/materialized views owned by `reporting`; no business module reads them.

## 14. Deliberately deferred

Serial/lot policy engines beyond the `*_policy` JSON (e.g. complex serial formats), tax and GL postings for transfers, MRP/capacity tables, machine maintenance, subcontracting (use `proc` + `wo` extension), by-product costing, multi-currency, RLS policies (decide in Phase 2).
