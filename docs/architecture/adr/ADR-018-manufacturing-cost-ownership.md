# ADR-018 — Manufacturing cost is owned by PMS; SMS holds immutable read-only snapshots

> Status: **Accepted (product-owner decision, 2026-12-12)** · Supersedes: the "no cost data crosses the boundary" implication of D6 in [doc 06](../06-decisions-assumptions-tradeoffs.md) (valuation, settlement, tax and postings stay out of scope) · Related: ADR-004, ADR-009, ADR-013, ADR-014, ADR-015 · Affects: docs [03 §4.9](../03-integration-contracts.md), [04 §10](../04-pms-database-design.md), [05](../05-roadmap-and-base-code-plan.md), [06](../06-decisions-assumptions-tradeoffs.md)

## 1. Context

The group no longer only resells. It **buys products from other companies, manufactures its own, and sells both** through SMS. SMS needs cost to show profitability and gross margin for manufactured goods, but:

- SMS has cost for **purchased** goods only: `purchase_order_item.unit_cost` (V11). `stock_unit` carries no cost. There is no COGS engine (Backlog I.1–I.4, H.x are proposed).
- Everything needed to cost a **manufactured** good (BOM, routing, material issues, labor time, overhead) exists only in PMS, which is a separate system with a separate database (ADR-001).
- Doc 06 D6 and ADR-014 deliberately excluded valuation, transfer pricing, tax, invoices and postings. That exclusion must stay, yet "no valuation" must not become "no cost".
- PMS already contains a single `item.standard_cost` number (V5). One number cannot carry breakdown, effective dating, per-factory difference or history.

## 2. Decision

1. **PMS is the single source of truth for manufacturing cost**: standard cost, its material / labor / machine / overhead breakdown, effective-dated standard revisions, actual production cost, production variance, and manufacturing cost history. SMS never calculates or maintains manufacturing cost as a master and never needs production-level data (consumption, labor time, work orders) to obtain it.
2. **SMS keeps read-only, immutable manufacturing cost snapshots** received from PMS, each preserving: factory / manufacturing legal entity, product (PMS item code, GTIN), production lot (and serial where unit-level), cost type (`STANDARD` or `ACTUAL`), amount per base UoM and currency, effective date (`effective_from`; the end of a standard revision is derived from the next revision), cost revision/version, and the PMS source reference. A new PMS revision or correction creates a **new** snapshot; old snapshots are never updated or deleted.
3. **A versioned cost integration contract** (doc 03 §4.9) carries standard revisions, finalized production costs, and auditable corrections, with idempotency, outbox/inbox delivery, out-of-order tolerance and reconciliation. Cost delivery is independent of shipment delivery and never blocks goods receipt.
4. **Six cost/price concepts stay distinct** (§3). They are never stored in each other's columns, and every margin figure states which cost it used.
5. **Purchased and manufactured goods have different cost origins** and both are first-class (§4). A sellable variant may be sourced by purchase, by manufacture, or both.
6. **Accounting readiness without accounting** (§6): no postings, valuation, WIP/FG valuation, variance accounting or intercompany settlement now; the data model must make each of them additive later.
7. **SMS margin for manufactured goods depends on PMS publishing finalized cost data.** Until then SMS may show an explicitly labelled *indicative* margin from the latest standard, never a final one.

## 3. The six concepts

| Concept | Meaning | Owner | Derived from | Mutability | Status |
|---|---|---|---|---|---|
| **Acquisition (purchase) cost** | What was paid to a supplier for goods bought | SMS for resale goods (PO item → receipt); PMS for raw materials it buys (`proc`) | Purchasing process | Append-only per receipt | SMS: data exists (V11); margin read model new |
| **Standard manufacturing cost** | Planned cost per base UoM from BOM version + routing version + rates, effective-dated, per factory | **PMS** | Cost roll-up | Immutable once approved; change = new revision | New (PMS Phase 4) |
| **Actual manufacturing cost** | Cost of what was really produced (lot/WO/unit) from actual material, labor, machine, overhead | **PMS** | Cost ledger of real consumption | Immutable once FINAL; change = correction version | New (PMS Phase 4) |
| **Inventory valuation cost** | Value carried on the books under an accounting policy (FIFO / average / standard…) per legal entity | **Future accounting module** | Policy applied to the three costs above | n/a | **Not built** |
| **Intercompany transfer price** | Price charged between legal entities for a transfer | **Future transfer-pricing layer** (doc 04 §10b) | Rules over cost or price lists | n/a | **Not built** |
| **Retail selling price** | What the customer pays | SMS pricing | Price lists, promotions | Versioned | Exists |

Rules that follow:
- A cost row never doubles as a valuation or a transfer price. No `valuation_amount` or `transfer_price` column is created now.
- Standard cost ≠ actual cost ≠ valuation cost: a future valuation policy *reads* standard and actual; it does not overwrite them.
- Shipment lines still carry **no price or value** (ADR-014 unchanged). Cost travels in its own events, not on shipments.

## 4. Buy + make + sell

```
                    ┌──────────── SMS (owns purchase cost) ───────────┐
 supplier ─► PO ─► receipt ─► stock_unit ──────────────┐              │
                                                        ▼              │
 PMS (owns manufacturing cost)                  unit cost basis        │
 BOM/routing/WO ─► standard revision ─┐         (read model, per unit)  │
                  ► final production  ├─ events ─► mfg_cost_snapshot ──►│─► margin = net price − cost basis
                    cost + corrections┘           (immutable)          │
                    └───────────────────────────────────────────────────┘
```

- **Purchased unit** → cost basis comes from the SMS purchase receipt that created it (`origin = PURCHASED`, `cost_type = ACQUISITION`, `FINAL`).
- **Manufactured unit** → cost basis comes from the snapshots matching its source trace (`origin = MANUFACTURED`). Precedence: unit-level `ACTUAL` > lot-level `ACTUAL` (both `FINAL`, highest version) > `STANDARD` effective on the lot's production date (`PROVISIONAL`).
- **Same variant, both sources** is normal (ADR-004 many-to-many link). Cost is attached to the **unit**, so margin is correct per unit regardless of how the variant is sourced, and mixed sourcing never averages unlike things in storage.
- The read model exposes `origin`, `cost_type`, `finality`, `currency`, `source_ref` on every figure; reports can group by `origin`.

## 5. Architecture

**PMS (`cost` schema, doc 04 §10):** cost rates; standard cost series and immutable revisions with element lines; append-only cost ledger; production cost results with element breakdown, versions and corrections; variance rows against the standard revision that applied. Per factory and legal entity throughout.

**SMS (doc 03 §4.9, V47+ feature-flagged, additive):** `mfg_cost_snapshot` + `mfg_cost_snapshot_element` (insert-only, DB trigger forbids UPDATE/DELETE), a derived unit cost-basis read model, inbound cost events, reconciliation pull. SMS holds **no** BOM, rate, work-order, consumption or variance calculation logic. The snapshot stores PMS's numbers as received.

**Contract (doc 03 §4.9, §5):** `pms.cost.standard_revision.published`, `pms.cost.production_finalized`, `pms.cost.correction_published` (v1), plus sync pull and a digest endpoint for reconciliation.

## 6. Accounting readiness (no accounting now)

Every PMS cost row and every SMS snapshot is built so a later accounting layer can attach without changing them:

| Future capability | Structural support now |
|---|---|
| Inventory valuation (RM / WIP / FG) | Cost ledger rows carry `inventory_state` (`RAW`/`WIP`/`FG`/`SCRAP`), `legal_entity_id`, `factory_id`, `currency`, `cost_element`, `qty`, `unit_cost`, `amount`, and the **inventory ledger id** they correspond to. A valuation module can value any state by policy without altering cost rows. |
| WIP and FG valuation | Production cost results are per work order with element breakdown and a link to the ledger rows; WIP = ledger rows not yet in a FINAL result. |
| Production variance accounting | Variance rows are typed (material price/usage, labor rate/efficiency, overhead spending/volume, scrap), reference the exact standard revision and production cost version, and are per element. |
| Intercompany | `legal_entity_id` on every cost row and snapshot; transfer layer references shipments by id and reads cost via the cost API (doc 04 §10b). Transfer price is a separate future table. |
| Posting trace | Rows are immutable and versioned; reserved nullable `posting_ref` is **not** created now (no empty columns); an accounting layer adds its own posting table keyed by row id. |
| Periods and currency | Rows carry `occurred_at` and `currency` (ISO 4217); no conversion in SMS or PMS now. |

## 7. Alternatives rejected

| Alternative | Why not |
|---|---|
| SMS owns standard cost, PMS owns actual | Two masters drift; variance needs both in one place. |
| SMS owns all cost, production data pushed in | Duplicates manufacturing logic; breaks isolation (ADR-001). |
| Put cost on shipment lines | Re-opens ADR-014; couples receipt to finance; cost may be final long after goods arrive. |
| One "cost" column per item | Cannot express breakdown, history, factory differences, or the three cost kinds. |
| Mutable "current cost" in SMS | Loses audit; breaks margin reproducibility for past sales. |

## 8. Consequences

- **Good:** one owner per cost; SMS stays free of manufacturing logic; margins are reproducible (immutable snapshots); purchased and manufactured margins coexist; accounting can be added later additively.
- **Cost:** a new integration surface (cost events, digest, reconciliation); SMS margin for manufactured goods waits on PMS Phase 4 and integration; units carry source-trace requirements (factory, item, lot) that the shipment contract must supply; two places hold cost numbers (PMS master, SMS snapshot) so reconciliation is mandatory.
- **PMS code impact:** `item.standard_cost` (V5, `Item`, DTOs, web form) is a single-number placeholder. It is **superseded** by `cost.standard_cost_*`. Until PMS Phase 4 it stays as a non-authoritative planning note; it must not be published to SMS. A later migration removes it (see doc 05).

## 9. Dependencies and sequencing

| # | Step | Depends on | Notes |
|---|---|---|---|
| 0 | This ADR + doc updates | — | Done with this change. |
| A | **SMS purchased-goods margin** (optional early track) | existing PO/receipt cost; link `stock_unit` ↔ receipt item; `COST_VIEW` permission | No PMS dependency. Gives margin for bought goods now. Unit-to-receipt link must be verified in code (`stock_movement.reference_*`). |
| B | PMS Phase 3: BOM, routing, work orders, consumption | PMS Phase 2 (done through 2c-1) | Prerequisite for any manufacturing cost. |
| C | PMS Phase 4: rates, standard revisions (approval), cost ledger, production cost, variance, finalize/correct flow, publish to outbox | B; UoM conversion (2a); legal entity (Phase 1 org) | Defines *when* a cost is FINAL. |
| D | PMS Phase 5: FG lots and shipments carry lot, factory, item, base-UoM quantity | B | Needed so SMS can join cost to units. |
| E | Phase 6 SMS slice: `legal_entity`, integration outbox/inbox, `product_link`, `inbound_shipment`, source-trace on `stock_unit` (**add `external_item_code`, `external_factory_ref`**), cost snapshots, unit cost-basis read model | C, D, doc 03 contracts v1 | Shipment trio first, cost events second, margin last. |
| F | SMS margin for manufactured goods (final) | **PMS publishes FINAL costs** (C + E) | Indicative standard-based margin may ship once standard revisions flow, labelled `PROVISIONAL`. |
| G | Future accounting / valuation / transfer pricing | F + finance scoping | Out of scope. |

## 10. Decisions still needed from the product owner (recommendations in brackets)

1. **Margin basis.** Specific identification per unit via its lot/unit snapshot [recommended]; alternatives (weighted average per variant/store) approach valuation policy and are deferred.
2. **Snapshot granularity.** Lot-level by default; unit-level only for items flagged `cost_granularity = UNIT` (typically serial-tracked, high value) [recommended].
3. **Currency.** Single functional currency per legal entity; amounts carry ISO code; SMS does no conversion and flags a cross-currency margin as "not comparable" [recommended]. Confirm initial currency (IDR?).
4. **Standard cost approval.** Only `APPROVED` revisions are published; approval workflow lives in PMS [recommended].
5. **When is actual cost FINAL.** At work-order close, with later changes as correction versions [recommended]; alternative: at period close.
6. **Overhead absorption.** Method per factory (per hour / % of material / per unit) is a PMS decision; the contract carries element amounts only.
7. **Who may see cost and margin in SMS.** New permissions `COST_VIEW` and `MARGIN_VIEW`; never exposed to storefront, hidden from sales roles by default [recommended].
8. **Standard cost for purchased goods.** Not required; purchased goods use acquisition cost only. Landed cost (freight, duty) is future (Backlog H).
9. **Commission and price approval on margin.** Whether commission tiers (V42) or price approvals use margin is out of scope here; decide before F.
10. **Existing stock without cost.** Backfill purchased units from receipts where traceable; otherwise cost basis = `UNKNOWN` and excluded from margin totals [recommended].
