# ADR-018 — Manufacturing cost is owned by PMS; SMS holds immutable read-only snapshots and reproducible margin records

> Status: **Accepted — all decisions closed by the product owner on 2026-12-12 (§10 cost decisions, §12 conflicts, §15 residual decisions); §17 lists small calls awaiting confirmation** · Related: ADR-004, ADR-009, ADR-013, ADR-014, ADR-015 · Affects: docs [03 §4.9–4.10](../03-integration-contracts.md), [04 §10](../04-pms-database-design.md), [05](../05-roadmap-and-base-code-plan.md), [06](../06-decisions-assumptions-tradeoffs.md)
> Scope guard: ADR-014 / D6 are unchanged — **no valuation, transfer pricing, tax, invoices or postings** in the current phase. Cost information is not valuation.

## 1. Context

The group no longer only resells. It **buys products from other companies, manufactures its own, and sells both** through SMS. SMS needs cost to show profitability and gross margin, but:

- SMS has cost for **purchased** goods only: `purchase_order_item.unit_cost` (V11). `stock_unit` carries no cost. There is no COGS engine (Backlog I.1–I.4, H.x are proposed).
- Everything needed to cost a **manufactured** good (BOM, routing, material issues, labor time, overhead) exists only in PMS, a separate system with its own database (ADR-001).
- PMS contains a single `item.standard_cost` number (V5). One number cannot carry breakdown, effective dating, per-factory difference, lifecycle or history.
- TATA will operate **multiple factories and retail entities**, so cost, price and margin must be reproducible per legal entity.

## 2. Decision

1. **PMS is the single source of truth for manufacturing cost**: standard cost and its material / labor / machine / overhead breakdown, effective-dated standard revisions with an approval lifecycle, actual production cost, production variance and cost history. SMS never calculates or masters manufacturing cost and never needs production-level data to obtain it.
2. **SMS keeps read-only, immutable manufacturing cost snapshots** received from PMS, each preserving factory/legal entity, product, lot (and serial for unit-level), cost type (`STANDARD`/`ACTUAL`), amount per base UoM, currency, effective date, cost version and the PMS source reference. New revisions and corrections create **new** snapshots; none is ever updated or deleted.
3. **A versioned cost integration contract** (doc 03 §4.9) carries approved standard revisions, finalized production costs and auditable corrections with idempotency, reliable delivery, out-of-order tolerance and reconciliation. Cost delivery is independent of shipment delivery and never blocks goods receipt.
4. **Six cost/price concepts stay distinct** (§3); every margin figure names the cost it used.
5. **Buy + make + sell**: purchased and manufactured goods have different cost origins; both are first-class (§4).
6. **Explicit cost status** (`KNOWN`, `PENDING`, `ESTIMATED`, `UNKNOWN`); cost is **never assumed to be zero** (§7).
7. **Reproducible margin**: cost snapshots are immutable and traceable, and every historical margin is persisted as an immutable **margin record** capturing the exact cost, selling price, currency and adjustments used; later changes create adjustment records, never edits (§8).
8. **Accounting readiness without accounting** (§6).
9. **SMS margin for manufactured goods becomes final only when PMS publishes finalized cost** (`KNOWN`). Until then SMS may show an `ESTIMATED`, clearly labelled margin; it must never be presented as final.
10. **Dedicated cost/margin permissions** (view, manage, approve, analyze, override) enforced in the backend as well as the frontend (§11).

## 3. The six concepts

| Concept | Meaning | Owner | Derived from | Mutability | Status |
|---|---|---|---|---|---|
| **Acquisition (purchase) cost** | What was paid to a supplier for goods bought | SMS for resale goods (PO item → receipt); PMS for raw materials it buys | Purchasing process | Append-only per receipt | Data exists (V11); margin read model new |
| **Standard manufacturing cost** | Planned cost per base UoM from approved BOM + routing + rates + overhead rules, effective-dated, per factory | **PMS** | Cost roll-up | Values immutable once approved; change = new revision | New (PMS Phase 4) |
| **Actual manufacturing cost** | Cost of what was really produced (lot/WO/unit) from real material, labor, machine, overhead | **PMS** | Cost ledger of real consumption | Immutable once FINAL; change = adjustment version | New (PMS Phase 4) |
| **Inventory valuation cost** | Value carried on the books under an accounting policy per legal entity | **Future accounting module** | Policy applied to the costs above | n/a | **Not built** |
| **Intercompany transfer price** | Price charged between legal entities | **Future transfer-pricing layer** (doc 04 §10b) | Rules over cost or price lists | n/a | **Not built** |
| **Retail selling price** | What the customer pays | SMS pricing | Price lists, promotions | Versioned | Exists |

Rules: a cost row never doubles as a valuation or transfer price; no `valuation_amount` / `transfer_price` column is created now; shipment lines still carry **no price or value** (ADR-014); **gross margin and markup are different measures** and are never labelled interchangeably (§8).

## 4. Buy + make + sell

```
 supplier ─► PO ─► receipt ─► stock_unit ─┐                    SMS owns purchase cost
                                          ▼
 PMS owns manufacturing cost       unit cost basis (read model: origin, type, status)
 BOM/routing/WO ─► standard ─┐             │
   (approved revisions)       ├─ events ─► mfg_cost_snapshot (immutable)
 actual (FINAL) + adjustments ┘             ▼
                                   margin_record (immutable; adjustment chain)
```

- **Purchased unit** → cost from the SMS purchase receipt that created it (`origin = PURCHASED`, `cost_type = ACQUISITION`, `cost_status = KNOWN`).
- **Manufactured unit** → cost from the snapshots matching its own source trace (`origin = MANUFACTURED`). Precedence: unit-level `ACTUAL` > lot-level `ACTUAL` (both `KNOWN`, highest version) > `STANDARD` effective **on the lot's `manufactured_at`** (`ESTIMATED`) > `PENDING` (lot produced, no final cost yet and no standard) > `UNKNOWN`.
- The same variant may be sourced both ways (ADR-004 many-to-many link). Cost attaches to the **unit**, so margin is right per unit and unlike things are never averaged in storage.
- "Latest standard" is **never** applied to units from earlier lots: an estimate uses the revision that was effective for *that lot's production date* (§10.1).

## 5. Architecture

**PMS (`cost` schema, doc 04 §10):** rates; overhead pools and allocation rules (per factory, effective-dated); standard cost series and revisions with the Draft → Submitted → Approved → Effective → Superseded lifecycle; append-only cost ledger; production cost with completeness checklist, versions and post-finalization adjustments; variance rows. Per factory and legal entity throughout.

**SMS (doc 03 §4.9–4.11, V47+ feature-flagged, additive):** `mfg_cost_snapshot` (+ elements, insert-only), unit cost-basis read model with `cost_status`, opening-cost entries and `cost_basis_transition`, `purchase_cost_reference`, **`margin_record`** (insert-only adjustment chain), margin threshold policies with bands, the backend-owned **price-approval case** (§16), permissions. SMS holds **no** BOM, rate, overhead, work-order, consumption or variance logic.

**Contract (doc 03 §4.9, §5):** `pms.cost.standard_revision.published`, `pms.cost.production_finalized`, `pms.cost.correction_published` (v1), a sync pull and a digest endpoint. Provisional production cost stays inside PMS and is **not** published in v1 (adding `pms.cost.production_provisional` later is additive).

## 6. Accounting readiness (no accounting now)

| Future capability | Structural support now |
|---|---|
| Inventory valuation (RM / WIP / FG) | Cost ledger rows carry `inventory_state` (`RAW`/`WIP`/`FG`/`SCRAP`), `legal_entity_id`, `factory_id`, `currency`, `cost_element`, `qty`, `unit_cost`, `amount`, and the **inventory ledger id**. A valuation module values any state by policy without altering cost rows. |
| WIP and FG valuation | Production cost is per work order with element breakdown and ledger links; WIP = ledger rows not yet in a FINAL result. |
| Production variance accounting | Typed variance rows (material price/usage, labor rate/efficiency, overhead spending/volume, scrap) reference the exact standard revision, overhead rule and cost version. |
| Intercompany | `legal_entity_id` on every cost row, snapshot and margin record; transfer layer references shipments by id and reads cost via the cost API. Transfer price is a separate future table. |
| Posting trace | Rows are immutable and versioned; an accounting layer adds its own posting table keyed by row id. No empty `posting_ref` column now. |
| Periods and currency | `occurred_at`, ISO 4217 `currency`, `reporting_currency`, `fx_rate_ref` (nullable until FX is activated, §10.3). |

## 7. Cost status model

Every cost basis (per unit/lot, in SMS) and every margin record carries `cost_status`:

| Status | Meaning | Amount | Margin |
|---|---|---|---|
| `KNOWN` | Authoritative: purchase receipt cost, FINAL PMS actual (or adjusted FINAL), or an approved opening cost backed by a document | required | final |
| `ESTIMATED` | Derived, not authoritative: standard cost effective at the lot's production date, or an opening/manual estimate. Records `estimate_basis` (`STANDARD_COST` \| `OPENING_ESTIMATE` \| `MANUAL_ESTIMATE`). **Never shown or stored as finalized actual.** | required | indicative, labelled |
| `PENDING` | A cost is expected (lot produced/received, final cost not yet published, no usable standard) | null | not computed; counted as "pending" |
| `UNKNOWN` | No basis and none expected (legacy stock, unmapped item) | null | not computed; counted as "unknown" |

Rules: **never assume zero** — a null amount with `PENDING`/`UNKNOWN` is stored as such (a CHECK constraint ties amount nullability to status); a genuine zero cost (e.g. promotional free goods) must be an explicit `KNOWN` entry with a declared reason. Totals report KNOWN, ESTIMATED, PENDING and UNKNOWN **separately**; unknown/pending are never summed as zero. Transitions (`PENDING → ESTIMATED → KNOWN`, `UNKNOWN → ESTIMATED/KNOWN` via approved opening cost) append rows and keep provenance (`source` = `RECEIPT` \| `PMS_SNAPSHOT` \| `OPENING_ENTRY`, source id, who/when/approved by).

## 8. Margin definitions and reproducibility safeguard

**Definitions (never interchanged):** per unit, *net selling price* = selling price after applied discounts/promotions, before tax and **excluding financing charges** on credit sales (§15.3).
- **Gross margin amount** = net selling price − unit cost
- **Gross margin %** = gross margin amount ÷ net selling price
- **Markup %** = gross margin amount ÷ unit cost

UI, reports and APIs label the measure explicitly. Price-approval thresholds use **gross margin %** (§10.8).

**Safeguard — immutable, traceable cost and reproducible margin.** Cost snapshots are immutable and traceable. Margin is *not* recomputed from live data; at the margin-recognition point SMS persists an insert-only **`margin_record`** that captures the exact inputs and result: stock unit/lot, sales order item, cost snapshot id and version (or opening-entry/receipt id), cost amount, `cost_status`, `cost_origin`, `cost_type`, estimate basis, original currency, reporting currency, exchange-rate ref and the rate value used, price list/version, gross price, each applied discount/adjustment, net selling price, margin amount, gross margin %, markup %, legal entity (seller) and store, calculated-at and calculated-by (system or user), and `supersedes_id`/`adjustment_reason`. Consequences:

- Later changes to a **selling price**, a promotion, a price list version or a **cost correction/finalization** never alter an existing record. They create an **adjustment record** (`reason` = `COST_FINALIZED` \| `COST_CORRECTED` \| `PRICE_ADJUSTED` \| `RETURN` \| `OPENING_COST_APPROVED` …) linked to the one it adjusts.
- Reports can show **as originally recorded** or **as adjusted (latest in chain)**, and a historical period can always be reproduced.
- Margin for multiple factories and retail entities stays consistent because each record is stamped with the seller legal entity, the cost's factory/legal entity and its currencies.

## 9. Alternatives rejected

| Alternative | Why not |
|---|---|
| SMS owns standard cost, PMS owns actual | Two masters drift; variance needs both in one place. |
| SMS owns all cost, production data pushed in | Duplicates manufacturing logic; breaks isolation (ADR-001). |
| Put cost on shipment lines | Re-opens ADR-014; couples receipt to finance; cost may be final long after goods arrive. |
| One "cost" column per item | Cannot express breakdown, history, factory differences, lifecycle, or cost kinds. |
| Margin derived on read from live cost and price | Not reproducible once price, discount or cost is corrected. |
| Mutable "current cost" in SMS, or defaulting unknown cost to 0 | Loses audit; overstates margin silently. |

## 10. Decisions (closed 2026-12-12)

**10.1 Margin basis.** Per unit, using the cost snapshot **associated with the actual inventory lot** (or unit-level snapshot where applicable). The latest standard cost is **never** used to retroactively recalculate historical lot margins. An `ESTIMATED` margin may use only the standard revision effective at the lot's production date; when `KNOWN` cost arrives it creates an adjustment record, not an overwrite (§8).

**10.2 Cost granularity.** Lot-level by default. Unit-level snapshots (`scope = UNIT`) for products flagged `cost_granularity = UNIT` in PMS, configurable per item for products needing individual traceability. A change of the flag applies only to lots produced after its effective date; earlier lots keep their granularity.

**10.3 Currency.** **IDR is the initial operating currency.** All cost, price and margin rows carry ISO 4217 codes: `currency` (original), `reporting_currency`, and `fx_rate_ref` (+ frozen `fx_rate`) where conversion applies. While every amount is IDR the reporting currency equals the original and `fx_rate_ref` is null. A margin whose cost and price currencies differ is **not computed** (`CURRENCY_MISMATCH`) until an FX rate master is activated; building that master is deferred, but no schema change is needed later (§15.5).

**10.4 Standard cost approval — required.** Lifecycle `DRAFT → SUBMITTED → APPROVED → EFFECTIVE → SUPERSEDED` (rejection returns `SUBMITTED → DRAFT` with a reason). `APPROVED` = approved but not yet in force (future-dated); `EFFECTIVE` = in force; `SUPERSEDED` = replaced by a later effective revision. Preparation and approval are **separate permissions** and the approver must differ from the preparer (maker-checker). Cost **values** are immutable from `SUBMITTED` on (content hash); only the lifecycle status moves, and every transition is recorded in an append-only history. Only revisions at `APPROVED` or later are published to SMS. The same lifecycle applies to labor/machine rates and overhead allocation rules.

**10.5 Actual cost finalization.** PMS produces `PROVISIONAL` actual cost while a work order is open or while required components are missing. A production cost becomes **`FINAL`** only when (a) the work order is **closed** and (b) a **completeness checklist** shows every required cost component accounted for (material issues/returns reconciled, labor and machine time posted, overhead allocated per the factory's rule, scrap recorded). A missing component can be waived only with `COST_OVERRIDE`, a reason, and an audit entry. After finalization, changes occur only as **post-finalization adjustments** (reason code, element amounts, preparer ≠ approver) that create a new cost version (`cost_version + 1`, `supersedes_id`); a finalized cost is never silently overwritten (DB trigger + service check). Only FINAL and adjusted-FINAL versions are published; adjusted versions go out as `pms.cost.correction_published`.

**10.6 Cost and margin permissions.** Dedicated permissions for view, manage, approve, analyze and override in **both** systems (§11), enforced in backend services/APIs (`@PreAuthorize` and field-level redaction so cost fields never leak through unrelated endpoints) with the frontend merely hiding UI. Never exposed to the storefront. Initial grants: **OWNER only** (§15.6).

**10.7 Overhead allocation.** Configured **per factory** through overhead pools and allocation rules supporting the bases `LABOR_HOURS`, `MACHINE_HOURS`, `PRODUCTION_QTY`, `DIRECT_LABOR_COST` (extensible, e.g. `DIRECT_MATERIAL_COST`). Rules are effective-dated and follow the §10.4 lifecycle; they are never edited once approved. Each standard revision and each production cost records the exact rule version used, so history stays explainable after a rule changes.

**10.8 Commission and price approval** (backend-owned workflow, §16).
- **Commission** (SMS commission tiers, V42) does **not** use manufacturing margin initially. Commission code must not read the margin read model or records (ArchUnit rule).
- **Price approval** may use **configurable gross-margin thresholds** (`margin_threshold_policy`, effective-dated, scoped by store / category / brand / variant and by cost origin), never hard-coded. Action per policy: `WARN`, `REQUIRE_APPROVAL` (through a backend-owned workflow built on the existing approval engine, §16) or `BLOCK`. Cost status `PENDING`/`UNKNOWN` never passes silently (default `REQUIRE_APPROVAL`). Thresholds are on **gross margin %**; markup is never used as the gate and never labelled as margin. The inputs used in an evaluation (cost, status, policy version) are frozen on the approval request.

**10.9 Existing stock without cost.** Never zero. Status `UNKNOWN` unless a basis exists. Purchased units whose receipt is traceable are backfilled as `KNOWN` (source `RECEIPT`). Authorized **opening-cost initialization** records an `opening_cost_entry` (unit/lot, amount, currency, basis, as-of date, evidence reference, entered by, approved by — separate permissions); it is `KNOWN` only when backed by evidence, otherwise `ESTIMATED` with `estimate_basis = OPENING_ESTIMATE`. Provenance is preserved forever; an estimate is **never** shown or exported as finalized actual cost and is superseded (not overwritten) when real cost arrives.

## 11. Permissions

Codes follow each system's existing style (`UPPER_SNAKE`, seeded by migration). **Initial grants: OWNER only, explicitly in the migration; no other role (including MANAGER, ADMIN, SPV) is granted automatically** (SMS V4 pattern does not auto-grant later permissions). Permissions stay granular so roles can be extended later.

| Capability | PMS (`iam.permission`) | SMS (`permission`) |
|---|---|---|
| View | `COST_VIEW` (standard, actual, breakdown) | `COST_VIEW` (unit/lot cost basis, snapshots); `MARGIN_VIEW` (margin on documents/records) |
| Manage / prepare | `COST_RATE_MANAGE`, `COST_OVERHEAD_CONFIG`, `COST_STD_PREPARE`, `COST_ADJUST` (prepare post-final adjustment) | `COST_MANAGE` (enter opening-cost entries), `MARGIN_POLICY_MANAGE` (thresholds) |
| Approve | `COST_STD_APPROVE` (revisions, rates, overhead rules), `COST_ADJUST_APPROVE`, `COST_ACTUAL_FINALIZE` | `COST_APPROVE` (opening costs, estimate → known reclassification) |
| Analyze | `COST_ANALYZE` (variance, cost analytics, exports) | `MARGIN_ANALYZE` (profitability reports, dashboards, exports) |
| Override | `COST_OVERRIDE` (waive a finalization component; audited, reason required) | `MARGIN_OVERRIDE` (approve/override below-threshold price or blocked margin; audited, reason required) |

Rules: preparer ≠ approver at the service level; every override writes an audit entry; endpoints and DTOs omit cost fields for callers without the view permission (not merely 403 on dedicated endpoints); negative tests per endpoint (matrix test, extended with each new endpoint); cost/margin access is also bounded by legal-entity and store scope (§12 C9).

## 12. Conflicts and amendments (all approved 2026-12-12)

| # | Conflict with an existing decision | Approved resolution |
|---|---|---|
| C1 | **Doc 06 A10 / earlier draft: "no FX or conversion".** Decision 10.3 needs ISO codes, reporting currency, FX references. | **Approved.** Fields exist now (null while IDR). **FX master implementation stays deferred.** Mixed-currency margin calculations are **rejected** (`CURRENCY_MISMATCH`) until FX support exists. Ownership: §15.5. |
| C2 | **Doc 03 §4.9 (earlier): margin "derived on read".** | **Approved.** Persisted, immutable `margin_record`s with an adjustment chain replace it (§8, doc 03 §4.10). |
| C3 | **"SMS must not master manufacturing cost" vs SMS-entered opening cost (10.9).** | **Approved.** For manufactured stock an SMS-entered opening cost is **only `ESTIMATED`**, with provenance; never `ACTUAL`. A PMS-published lot cost replaces it through an auditable transition; the original estimate is preserved (§15.4). |
| C4 | **Immutable approved standards vs lifecycle states.** | **Approved.** Cost values immutable (hash + trigger); only `status` moves, with append-only status history. Effectivity lookups never depend on the status field. |
| C5 | **"Latest standard" vs 10.1.** | **Approved.** A historical estimate uses the standard effective at the **lot's production date**. |
| C6 | **Price approval needs cost before a unit exists.** | **Approved.** Price approval uses a **forward-looking cost** with **frozen inputs** (§15.2, §16). It is prospective, never a retroactive recalculation of history. |
| C7 | **Provisional actual cost vs "SMS depends on finalized cost".** | **Approved.** Provisional manufacturing cost remains owned by PMS and is not published in v1. |
| C8 | **Commission (V42) vs margin.** | **Approved.** Commission calculations exclude margin (architecture test). |
| C9 | **SMS store scope is thin (doc 01 §3.2).** | **Approved.** Store (and legal-entity) scope is enforced in **every** cost and margin endpoint from day one, in the data layer, with negative tests. |
| C10 | **ADR-014 / D6.** | **Approved: ADR-014 unchanged.** |
| C11 | **New: SMS is the authoritative FX master (§15.5) yet PMS must run standalone (ADR-001).** | PMS consumes published FX data **read-only and optionally**; with no SMS, PMS stays IDR-only and multi-currency is disabled. The FX master may later move to a finance system without changing consumers (published contract). |
| C12 | **New: the existing sales price approval lets the client choose the workflow code, triggers only on price deviation, stores no inputs and has no revalidation** (`SalesOrderService`, §16.1). | Replaced by a **backend-owned** approval workflow (§16); the client-supplied `workflowCode` is no longer authoritative. |

No conflict with ADR-001/009/013/015: PMS still owns manufacturing cost and production logic; SMS owns purchase cost, selling price, margin records, price approval and commercial policy.

## 13. Consequences

- **Good:** one owner per cost; no manufacturing logic in SMS; reproducible margins across factories and retail entities; honest unknown/pending/estimated reporting; accounting can be added additively.
- **Cost:** a new integration surface (cost events, digest, reconciliation); persisted margin records and adjustment chains add storage and a restatement job; manufactured margin waits on PMS Phase 4 and integration; shipments must carry join keys; maker-checker and permission matrices add admin work.
- **PMS code impact:** `item.standard_cost` (V5, `Item`, DTOs, web form) is superseded by `cost.standard_cost_*`; it stays a non-authoritative planning note until PMS Phase 4, must never be published to SMS, and is removed by a migration then (doc 05).

## 14. Dependencies and sequencing

| # | Step | Depends on | Notes |
|---|---|---|---|
| 0 | This ADR + doc updates | — | Done. |
| A | **SMS purchased-goods margin** (optional early track) | existing PO/receipt cost; recognition hooks on delivery-item `DELIVERED` and pickup handover (§15.1); link `stock_unit` ↔ receipt item (verify `stock_movement.reference_*`); `COST_VIEW`/`MARGIN_VIEW`/`MARGIN_ANALYZE` permissions; cost-status model; `margin_record`; legal-entity/store scope guard; residual decisions §15 (closed) | No PMS dependency. Builds the read model and margin records the manufactured side plugs into. |
| P0 | **Backend-owned price-approval foundation** (§16): server-resolved workflow, `price_approval_case` with frozen inputs, audit events, authority checks, revalidation, release gate; uses the existing price-deviation trigger and records cost as "not evaluated" | none (SMS only); existing `sales.SalesOrderService` and approval engine | **Must precede any margin-based approval.** Replaces the client-chosen `workflowCode` (C12). |
| A2 | Margin thresholds in price approval, `purchase_cost_reference`, opening-cost entries | A, P0 | Plugs cost basis and `margin_threshold_policy` bands into the P0 case; thresholds on gross margin %. |
| B | PMS Phase 3: BOM, routing, work orders, consumption | PMS Phase 2 (done through 2c-1) | Prerequisite for any manufacturing cost. |
| C | PMS Phase 4: rates, overhead rules, standard lifecycle and approval, cost ledger, provisional/final cost with completeness checklist, adjustments, variance, publish | B; UoM conversion (2a); legal entity (Phase 1 org); PMS permissions | Implements 10.4, 10.5, 10.7. |
| D | PMS Phase 5: shipments carry lot, `manufactured_at`, factory, item code, base-UoM qty | B | Join keys for cost. |
| E | Phase 6 SMS slice: `legal_entity`, outbox/inbox, `product_link`, `inbound_shipment`, trace fields, snapshots, cost-basis read model | C, D, contracts v1 | Shipment trio → cost trio → margin. |
| F | SMS margin for manufactured goods (`KNOWN`) | **PMS publishes FINAL costs** (C + E) | `ESTIMATED` margin (standard at production date) may ship once standard revisions flow. |
| G | Future FX master, valuation, accounting, transfer pricing | F + finance scoping | Out of scope. |

## 15. Residual decisions (closed 2026-12-12)

**15.1 Margin record creation.** A `margin_record` is created at **actual delivery or pickup handover**, never at order, approval or payment.
- *Delivery:* when a delivery item becomes `DELIVERED` (`DeliveryItemStatus`); *pickup:* when the fulfillment group is handed over (`handed_over_at`, storefront pickup) or a walk-in handover is recorded. Exact hook points to be confirmed in code at implementation (verify `DeliveryService`, pickup handover service).
- **Partial fulfillment:** one record per physically handed-over unit; undelivered or rejected items get none. Idempotency key `(fulfillment_item_ref, stock_unit_id)` so retries never duplicate.
- **Returns and corrections:** linked **adjustment records** (`adjustment_reason` = `RETURN` or `CORRECTION`/`COST_*`/`PRICE_ADJUSTED`), `supersedes_id` + `return_ref`; originals untouched. Sales-return documents (Backlog K.1/K.2) are not built; until then repossession/warranty returns (V16) are the only return sources — dependency, not a blocker for delivery-time records.

**15.2 Cost basis before a unit exists** (price approval, quotes, order pricing). The reference is **approved** cost data by origin, with all inputs and source references frozen on the approval line:
| Sourcing | Cost reference | `cost_basis_kind` |
|---|---|---|
| Purchased goods | **approved acquisition / expected purchase cost** (approved supplier cost for the variant, §16.4) | `PURCHASED_EXPECTED` |
| Manufactured goods | **approved standard manufacturing cost**, `EFFECTIVE` for the resolved source factory | `MANUFACTURED_STANDARD` |
| Assembled goods | **approved derived manufacturing cost** — the PMS standard roll-up of the assembled item from its approved components (still PMS-owned; SMS never sums components itself) | `ASSEMBLED_DERIVED` |
Never substitute zero. If no approved cost is available the line is `cost_status = UNKNOWN`/`PENDING`, the policy's `on_unknown_cost` action applies (default `REQUIRE_APPROVAL`) and approvers see "cost unavailable". *(My call, confirm §17.1: when units are already reserved for the line — reservation begins at price-approval submission today — the reserved units' own cost basis (`UNIT_ACTUAL`) is used instead of the references above, since it is more accurate.)*

**15.3 Installment sales.** Product gross margin **excludes** financing charges, interest and installment administration fees. They are kept separate; financing income/expense is reported separately and never blended into product margin. Today the plan total (`store_product_payment_plan.total_price`) embeds financing, so `financing_component = plan total − cash price` is frozen on the order line/approval line/margin record and removed before computing product net price. (No separate administration-fee field exists today; if added it follows the same rule.)

**15.4 Opening cost.** Approved: `ESTIMATED`-only for manufactured stock; provenance and history preserved; **replaced only by a confidently matched PMS lot cost**; an estimate is never represented as actual manufacturing cost.
- *Confident match* = exact `(factory_ref, pms_item_code, lot_no)` (plus serial for unit scope) against a `KNOWN` snapshot. Fuzzy or inferred matches are never automatic; a user with `COST_APPROVE` may approve a manual match with a reason.
- *Auditable transition:* `cost_basis_transition(id, stock_unit_id|lot_ref, from_opening_entry_id, to_snapshot_id, match_type[EXACT_AUTO|MANUAL_APPROVED], approved_by NULL, transitioned_at, reason)`, insert-only. The opening entry is **kept**; the read model simply selects the newer basis. A margin adjustment record (`OPENING_COST_REPLACED`) is written for affected already-recognised sales.

**15.5 FX ownership.** **Finance owns FX policy and rate approval.** **SMS maintains the authoritative FX master initially**; **PMS consumes published FX data read-only** (optional; PMS runs IDR-only without it, C11). **Implementation remains deferred.** Until FX support exists every mixed-currency calculation is rejected, not approximated. When built: `fx_rate(id, from_ccy, to_ccy, rate, rate_type, effective_from, source, status[DRAFT|APPROVED], approved_by)` with maker-checker, published through a versioned `sms.fx.rate_published` event/pull API; margin and cost rows freeze `fx_rate_ref` and the value used.

**15.6 Default role grants.** The new cost and margin permissions are granted to **OWNER only** initially, explicitly in the migration. **No automatic grants to any other role**, including MANAGER, ADMIN and SPV. Permissions stay granular (§11) so roles can be expanded later by configuration without code change.

## 16. Backend-owned price approval

### 16.1 Current state (verified in code)
`sales.SalesOrderService` already has a price-approval flow, but it cannot carry margin-based approval safely:
- It triggers only when an item's `finalPrice` differs from `referencePrice` (`recomputeRequiresPriceApproval`); order-level discount (`order_discount_amount`) is not part of the check; there is no cost or margin input.
- The **client** supplies the `workflowCode` (`SubmitPriceApprovalRequest`), so the approval path is not backend-owned.
- The generic `ApprovalRequest` stores only `referenceType`/`referenceId`; **no inputs are frozen**. The price list is "mutable in place" (V7), so an approved price can silently go stale.
- Authority = the role on each workflow step; there is no margin-based authority, no self-approval check, no revalidation, no override path.
- Release only checks that the linked request is `APPROVED`.

### 16.2 Rule
Margin-based price approval is **not implemented until this foundation exists** (sequencing: P0 before A2, §14). The foundation can ship first using the existing deviation trigger, with cost inputs recorded as "not evaluated"; margin thresholds plug into it when cost basis exists.

### 16.3 Design (SMS, new `sales` sub-module; schema in doc 03 §4.11)
1. **Backend resolves everything.** On submit, the server evaluates each line (price deviation, order discount, margin policy, cost availability), decides whether approval is needed, selects the **workflow by band** from `margin_threshold_policy`, and creates a `price_approval_case`. A client-sent workflow code is ignored or validated against the resolved one.
2. **Frozen inputs.** Each evaluated line is stored insert-only: reference and final price, financing component and product net price, price list reference/hash, cost basis kind, cost amount, currency, `cost_status`, source reference and version (PO item / standard revision / derived roll-up / unit), threshold policy id and version, resulting margin, band and result.
3. **Approval authority.** Band → workflow → approver roles (existing engine), **plus** service-level checks: approver ≠ requester; margin detail visible only with `MARGIN_VIEW`; a `BLOCK` band cannot be approved through the workflow and needs `MARGIN_OVERRIDE` with a reason; every decision is an audit event.
4. **Audit history.** Append-only `price_approval_event` stream (submitted, evaluated, step decided, approved, rejected, revalidated, expired, superseded, override applied, release blocked) with actor, time, inputs hash.
5. **Revalidation.** An approved case is revalidated at release and at margin-relevant changes, and by a scheduled job. Triggers: price list change for the variant/store/term; new effective standard revision, approved expected-purchase-cost change, PMS cost correction, or reserved-unit cost change; threshold policy or band change; currency/FX change; approval validity expiry (`valid_until`). Result: if the recomputed margin is **not worse** than the approved band and cost status did not regress → `REVALIDATED_OK` (new evaluation appended, same approval stands); otherwise → `REVALIDATION_REQUIRED`, release blocked until a new case is approved. Approved cases are never edited; a new evaluation or a superseding case is appended.
6. **Release gate.** `release`/`confirm` require an `APPROVED`, non-stale case when approval is required; the sales order flag `requiresPriceApproval` is set by the server rule, not only by price deviation.
7. **Visibility.** The salesperson sees only "approval required" and coded reasons; cost, margin and policy values are shown only to holders of `MARGIN_VIEW` (approvers).
8. **Link to margin.** `margin_record` stores `price_approval_case_id`/line so an approved exception is traceable at recognition.

### 16.4 Expected purchase cost
The approved acquisition reference for purchased goods is a **SMS-owned, approved, effective-dated** record per variant (and optionally supplier): `purchase_cost_reference` with Draft → Submitted → Approved lifecycle (maker ≠ checker, `COST_MANAGE`/`COST_APPROVE`), fed initially from approved PO items and supplier quotes. It is a **purchase** cost (SMS-owned), not a manufacturing cost and not valuation.

## 17. My calls in this closure (please confirm; they do not reopen your decisions)

1. **Reserved units first.** For approval lines whose units are already reserved, use the units' own cost basis; the §15.2 reference table applies when no unit is reserved.
2. **"Assembled goods"** are goods assembled in a PMS process (BOM roll-up); their derived cost is PMS-owned. A **commercial bundle** sold by SMS (e.g. tiered/bundle promotions) is *not* an assembled good: each component line carries its own cost basis. If you meant bundles assembled at the store, tell me — that would need a PMS-owned assembly or a new SMS rule.
3. **Negotiated installment discounts** reduce the **product component**; the frozen financing component stays as in the price list (§15.3).
4. **Defaults:** approval validity 7 days; revalidation tolerance = any decrease of gross margin % below the approved band or any cost-status regression (both configurable settings).
5. **Storefront prices** are not negotiated and do not use this flow; applying the same thresholds as a warning when publishing prices/promotions is a possible later addition, not in scope.
6. **Margin threshold bands**, not a single minimum, define action and workflow per policy (doc 03 §4.10).
