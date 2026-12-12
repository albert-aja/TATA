# ADR-018 — Manufacturing cost is owned by PMS; SMS holds immutable read-only snapshots and reproducible margin records

> Status: **Accepted — decisions closed by the product owner on 2026-12-12 (§10)** · Related: ADR-004, ADR-009, ADR-013, ADR-014, ADR-015 · Affects: docs [03 §4.9–4.10](../03-integration-contracts.md), [04 §10](../04-pms-database-design.md), [05](../05-roadmap-and-base-code-plan.md), [06](../06-decisions-assumptions-tradeoffs.md)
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

**SMS (doc 03 §4.9–4.10, V47+ feature-flagged, additive):** `mfg_cost_snapshot` (+ elements, insert-only), unit cost-basis read model with `cost_status`, opening-cost entries with provenance, **`margin_record`** (insert-only adjustment chain), margin threshold policies, permissions. SMS holds **no** BOM, rate, overhead, work-order, consumption or variance logic.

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

**10.6 Cost and margin permissions.** Dedicated permissions for view, manage, approve, analyze and override in **both** systems (§11), enforced in backend services/APIs (`@PreAuthorize` and field-level redaction so cost fields never leak through unrelated endpoints) with the frontend merely hiding UI. Never exposed to the storefront.

**10.7 Overhead allocation.** Configured **per factory** through overhead pools and allocation rules supporting the bases `LABOR_HOURS`, `MACHINE_HOURS`, `PRODUCTION_QTY`, `DIRECT_LABOR_COST` (extensible, e.g. `DIRECT_MATERIAL_COST`). Rules are effective-dated and follow the §10.4 lifecycle; they are never edited once approved. Each standard revision and each production cost records the exact rule version used, so history stays explainable after a rule changes.

**10.8 Commission and price approval.**
- **Commission** (SMS commission tiers, V42) does **not** use manufacturing margin initially. Commission code must not read the margin read model or records (ArchUnit rule).
- **Price approval** may use **configurable gross-margin thresholds** (`margin_threshold_policy`, effective-dated, scoped by store / category / brand / variant and by cost origin), never hard-coded. Action per policy: `WARN`, `REQUIRE_APPROVAL` (through the existing approval engine) or `BLOCK`. Cost status `PENDING`/`UNKNOWN` never passes silently (default `REQUIRE_APPROVAL`). Thresholds are on **gross margin %**; markup is never used as the gate and never labelled as margin. The inputs used in an evaluation (cost, status, policy version) are frozen on the approval request.

**10.9 Existing stock without cost.** Never zero. Status `UNKNOWN` unless a basis exists. Purchased units whose receipt is traceable are backfilled as `KNOWN` (source `RECEIPT`). Authorized **opening-cost initialization** records an `opening_cost_entry` (unit/lot, amount, currency, basis, as-of date, evidence reference, entered by, approved by — separate permissions); it is `KNOWN` only when backed by evidence, otherwise `ESTIMATED` with `estimate_basis = OPENING_ESTIMATE`. Provenance is preserved forever; an estimate is **never** shown or exported as finalized actual cost and is superseded (not overwritten) when real cost arrives.

## 11. Permissions

Codes follow each system's existing style (`UPPER_SNAKE`, seeded by migration). **Default grants: none to sales, driver, surveyor or collector roles; owner-level roles receive them explicitly in the migration** (SMS V4 pattern does not auto-grant later permissions).

| Capability | PMS (`iam.permission`) | SMS (`permission`) |
|---|---|---|
| View | `COST_VIEW` (standard, actual, breakdown) | `COST_VIEW` (unit/lot cost basis, snapshots); `MARGIN_VIEW` (margin on documents/records) |
| Manage / prepare | `COST_RATE_MANAGE`, `COST_OVERHEAD_CONFIG`, `COST_STD_PREPARE`, `COST_ADJUST` (prepare post-final adjustment) | `COST_MANAGE` (enter opening-cost entries), `MARGIN_POLICY_MANAGE` (thresholds) |
| Approve | `COST_STD_APPROVE` (revisions, rates, overhead rules), `COST_ADJUST_APPROVE`, `COST_ACTUAL_FINALIZE` | `COST_APPROVE` (opening costs, estimate → known reclassification) |
| Analyze | `COST_ANALYZE` (variance, cost analytics, exports) | `MARGIN_ANALYZE` (profitability reports, dashboards, exports) |
| Override | `COST_OVERRIDE` (waive a finalization component; audited, reason required) | `MARGIN_OVERRIDE` (approve/override below-threshold price or blocked margin; audited, reason required) |

Rules: preparer ≠ approver at the service level; every override writes an audit entry; endpoints and DTOs omit cost fields for callers without the view permission (not merely 403 on dedicated endpoints); negative tests per endpoint (matrix test, extended with each new endpoint); cost/margin access is also bounded by legal-entity and store scope (§12 C9).

## 12. Conflicts and amendments flagged

| # | Conflict with an existing decision | Resolution |
|---|---|---|
| C1 | **Doc 06 A10 / earlier ADR draft: "no FX or conversion in SMS or PMS."** Decision 10.3 requires ISO codes, reporting currency and exchange-rate references. | Amended: schema carries the fields now; IDR only so `fx_rate_ref` is null; mismatched currencies are refused rather than converted; **FX rate master and its owner are deferred** (§15.5). |
| C2 | **Doc 03 §4.9 (earlier): margin "derived on read", reproducibility via old versions.** Insufficient once price, discount or cost can change. | Replaced by persisted immutable `margin_record` with adjustment chain (§8, doc 03 §4.10). |
| C3 | **"SMS must not maintain manufacturing cost as a master" vs authorized opening-cost initialization in SMS (10.9).** Opening cost for *manufactured-origin* legacy stock would be SMS-entered manufacturing cost. | Opening entries are **provenance-tagged estimates/entries**, never a cost master and never `ACTUAL`/PMS-authoritative; for manufactured origin they are `ESTIMATED` unless PMS publishes cost for that lot. Preferred route: PMS publishes an opening/finalized cost for the lot. **Needs owner confirmation (§15.4).** |
| C4 | **Immutability of approved revisions vs lifecycle states `EFFECTIVE`/`SUPERSEDED` (10.4).** | Cost **values** immutable (hash + trigger); only a status field moves, with append-only history; effectivity lookups use `effective_from` and the next revision's start, not the status. |
| C5 | **ADR draft said indicative margin from "latest standard"; 10.1 forbids retroactive use of latest standard.** | Wording fixed: estimate uses the standard effective at the lot's production date; later `KNOWN` cost creates an adjustment record. |
| C6 | **Price approval needs a cost before a unit exists; 10.1 forbids using latest standard retroactively.** | Forward-looking guard uses a prospective cost reference (not a historical recalculation) and freezes its inputs on the approval request (§15.2). |
| C7 | **Provisional actual cost (10.5) vs "SMS margin depends on finalized cost".** | Provisional stays in PMS and is not published in v1; SMS shows `ESTIMATED`/`PENDING` until FINAL. |
| C8 | **Commission (V42) vs margin.** | Commission explicitly excluded; guarded by an architecture test. |
| C9 | **Doc 01 §3.2: SMS store-scope enforcement is thin.** Cost/margin data cannot rely on that. | Cost/margin endpoints enforce legal-entity/store scope from day one; this is a dependency on (or an inclusion of) the SMS scope-guard work. |
| C10 | **Doc 06 D6 / ADR-014 (no valuation).** | Unchanged and not violated: opening costs, margin records and cost statuses are provenance and profitability data, not valuation, WIP/FG valuation or postings. |

No conflict with ADR-001/009/013/015: PMS still owns manufacturing cost and production logic; SMS owns purchase cost, selling price, margin records and commercial policy.

## 13. Consequences

- **Good:** one owner per cost; no manufacturing logic in SMS; reproducible margins across factories and retail entities; honest unknown/pending/estimated reporting; accounting can be added additively.
- **Cost:** a new integration surface (cost events, digest, reconciliation); persisted margin records and adjustment chains add storage and a restatement job; manufactured margin waits on PMS Phase 4 and integration; shipments must carry join keys; maker-checker and permission matrices add admin work.
- **PMS code impact:** `item.standard_cost` (V5, `Item`, DTOs, web form) is superseded by `cost.standard_cost_*`; it stays a non-authoritative planning note until PMS Phase 4, must never be published to SMS, and is removed by a migration then (doc 05).

## 14. Dependencies and sequencing

| # | Step | Depends on | Notes |
|---|---|---|---|
| 0 | This ADR + doc updates | — | Done. |
| A | **SMS purchased-goods margin** (optional early track) | existing PO/receipt cost; link `stock_unit` ↔ receipt item (verify `stock_movement.reference_*`); `COST_VIEW`/`MARGIN_VIEW`/`MARGIN_ANALYZE` permissions; cost-status model; `margin_record`; legal-entity/store scope guard; decisions §15.1, §15.3 | No PMS dependency. Builds the read model and margin records the manufactured side plugs into. |
| A2 | SMS opening-cost entries and margin thresholds (price approval) | A; approval-engine hook for price/discount approval (**verify where SO price approvals are triggered**; none found in `pricing` package) | Threshold policies, approval inputs frozen. |
| B | PMS Phase 3: BOM, routing, work orders, consumption | PMS Phase 2 (done through 2c-1) | Prerequisite for any manufacturing cost. |
| C | PMS Phase 4: rates, overhead rules, standard lifecycle and approval, cost ledger, provisional/final cost with completeness checklist, adjustments, variance, publish | B; UoM conversion (2a); legal entity (Phase 1 org); PMS permissions | Implements 10.4, 10.5, 10.7. |
| D | PMS Phase 5: shipments carry lot, `manufactured_at`, factory, item code, base-UoM qty | B | Join keys for cost. |
| E | Phase 6 SMS slice: `legal_entity`, outbox/inbox, `product_link`, `inbound_shipment`, trace fields, snapshots, cost-basis read model | C, D, contracts v1 | Shipment trio → cost trio → margin. |
| F | SMS margin for manufactured goods (`KNOWN`) | **PMS publishes FINAL costs** (C + E) | `ESTIMATED` margin (standard at production date) may ship once standard revisions flow. |
| G | Future FX master, valuation, accounting, transfer pricing | F + finance scoping | Out of scope. |

## 15. Residual decisions opened by this closure (need the owner; recommendations given)

1. **Margin recognition point.** When is the `margin_record` created? [Delivery completion / pickup handover — when the unit leaves inventory; to be verified against existing delivery and pickup hooks.] Alternatives: order confirmation (units may not be allocated), payment.
2. **Forward-looking cost for price approval** (no unit yet). [Cost basis of the unit(s) that would be allocated if known; otherwise the latest `KNOWN` lot cost for the variant and source, falling back to the currently effective standard as `ESTIMATED`; inputs frozen on the approval request.] This is prospective, not a historical recalculation.
3. **Selling price on credit/installment sales.** [Margin uses the cash-equivalent net price, excluding financing charges/interest; financing income is reported separately.] Needs confirmation because SMS sells on installment credit.
4. **SMS-entered opening cost for manufactured-origin legacy stock (C3).** [Allowed only as `ESTIMATED` with provenance, auto-superseded when PMS publishes the lot's cost; PMS-published opening cost preferred.]
5. **FX rate master owner and source** (deferred; IDR only now). [Each system owns the rates it converts with; margin records freeze the rate value used.]
6. **Role default grants.** [OWNER receives all cost/margin permissions; MANAGER `MARGIN_VIEW`, `COST_VIEW` only if the owner enables; sales roles none.]
