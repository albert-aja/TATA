# 06 — Product-Owner Decisions, Assumptions, Trade-offs and Phase Scope

> Status: Draft · Date: 2026-12-11 · Records decisions made after the first review of docs 01–05, where they changed those documents, and a clear line between **current-phase requirements** and **future capabilities**.

## 1. Decisions taken

| # | Decision | Applied in |
|---|---|---|
| D1 | **One Supabase Auth project** initially for staff and customers. Authentication ≠ authorization. SMS, PMS and E-commerce keep their own business profiles; each management system manages its own roles, permissions and location assignments. Stay flexible for separate identity infrastructure later. | 02 §6, ADR-002, ADR-012 |
| D2 | **Serial and lot/batch tracking both supported; pallet/container tracking is a separate logistics concept**; configurable per SKU. PMS→SMS preserves serial, lot, pallet and shipment references; SMS creates its own records with source traceability. | ADR-013; 03 §4.5; 04 |
| D3 *(revised)* | Transfers have three layers (physical / valuation / settlement). **Only the physical layer plus operational classification is built now.** Transfer pricing, valuation and settlement are documented future considerations; the earlier "configurable pricing rules" design is kept only as a future appendix (04 §10b). | ADR-014; 03 §4.7 |
| D4 (A1) | **Multiple legal entities.** Organization, Legal Entity and Operating Location (store/factory) are distinct. Each factory and store belongs to exactly one legal entity; one entity may own many. Initial deployment may use one entity; no design may assume that. | ADR-015; 02 §8, §8.1; 04 `org`; 03 §4.7 |
| D5 (A3) | **SMS manages discrete stock units only.** Lot-tracked goods from PMS become individual SMS stock units, each retaining its source lot (20 units of `LOT-202612-001` → 20 units). **No bulk lot-quantity inventory in SMS now.** Shipment, pallet, lot and serial references are preserved. | 03 §4.5, §4.8; 05 Phase 6 |
| D6 (A5) | **No tax calculation/reporting, invoice generation, accounting journals/postings, or intercompany accounting settlement** in the current phase. Physical inventory movements and operational transfer documents are in scope. No partial accounting or tax subsystem. | 03 §4.7; 04 §10, §10b; 05 |
| D7 (ADR-018) | **PMS owns manufacturing cost** (standard with material/labor/overhead breakdown, effective-dated revisions with Draft→Submitted→Approved→Effective→Superseded approval lifecycle, actual production cost, variance, history; per factory/legal entity). **SMS holds immutable read-only snapshots** and uses them for margin. Purchase cost, standard cost, actual cost, inventory valuation cost, transfer price and retail price remain distinct. Business is **buy + make + sell**. No accounting built; model stays accounting-ready. | 03 §4.9; 04 §10; adr/ADR-018 |
| D8 (ADR-018 §10, closed 2026-12-12) | Margin per unit from the cost snapshot of the actual lot, never retroactively from the latest standard; lot-level cost by default, unit-level where configured; **IDR initial currency** with ISO 4217, reporting currency and FX-reference fields (FX master deferred); standard cost approval required with separate prepare/approve permissions; actual cost **FINAL only at WO close with required components accounted**, provisional kept in PMS, post-final adjustments as new versions; dedicated cost/margin permissions (view, manage, approve, analyze, override) enforced in the backend; per-factory, effective-dated overhead allocation (labor hours, machine hours, quantity, direct labor cost); commission excludes manufacturing margin, price approval uses configurable **gross-margin %** thresholds (gross margin ≠ markup); unknown/pending/estimated/known **cost statuses**, never zero, authorized opening-cost entries with provenance; **margin records are immutable and reproducible** (cost, price, currency, adjustments captured; later changes are adjustment records). | 03 §4.9–4.10; 04 §10; adr/ADR-018 §10 |
| D9 (ADR-018 §12, §15, §16; closed 2026-12-12) | All conflicts C1–C10 approved (C11 FX consumption and C12 price-approval replacement added). **Margin records at actual delivery/pickup handover** (partial fulfillment per unit; returns/corrections as linked adjustments). **Forward-looking cost** for price approval from approved purchase/standard/derived cost, inputs frozen, never zero. **Installment financing excluded** from product margin. **Opening cost ESTIMATED-only** for manufactured stock, replaced only by an exact-matched PMS lot cost via an auditable transition. **FX**: Finance owns policy, SMS authoritative master, PMS read-only, deferred, mixed currency rejected. **Cost/margin permissions OWNER only**, granular. **Backend-owned price-approval workflow** (frozen inputs, configurable bands, authority, audit, revalidation) built before margin-based approval. | adr/ADR-018 §12, §15, §16; 03 §4.10–4.11 |

## 2. Current phase vs future capability

| Topic | **Current phase (in scope)** | **Future (documented, not built)** |
|---|---|---|
| Identity | One Supabase project; identity-only JWT; local profiles/roles/scopes per system; multi-issuer abstraction; customer-token rejection tests | Separate staff pool or other IdP; optional directory service |
| Org structure | Organization config, 1..n legal entities, factories/stores each in one entity, `LEGAL_ENTITY` scope | Entity-level reporting packs; consolidation |
| Tracking | Per-item serial/lot flags, pallets as logistics entity, full trace across PMS→SMS | Advanced serial formats/policies |
| SMS inventory | Discrete `stock_unit`s with source-trace fields; lot as a reference on each unit | Bulk lot-quantity inventory (separate, larger SMS enhancement) |
| Transfers | Shipment, pallets, serials, lots, dispatch/receipt, reconciliation; `transfer_type` (same-entity / intercompany / external) derived from entities; intercompany dispatch permission + receiver entity acknowledgement; ownership change at receipt | Valuation, configurable transfer-pricing rules, settlement (internal charge / intercompany / commercial invoice) |
| Finance | Operational production costing in PMS: standard cost + breakdown, effective-dated revisions, actual cost, variance, history; SMS read-only cost snapshots and margin (no postings) | Tax, invoices, journal entries, accounting/ERP integration, intercompany settlement |
| Integration | Shipment events, product/location links, outbox/inbox, idempotency (Phase 6, optional) | Optional `valuation` block on events, settlement events, sales-demand, production requests |

Rule of thumb: if it needs a price, a tax rate, a journal or an invoice number, it is future. **Cost information (standard/actual manufacturing cost) is not valuation and is in scope (D7); inventory valuation, WIP/FG valuation, variance postings and transfer pricing are still future.**

## 3. What the clarifications changed

- **Removed from current scope:** `tp` schema, `transferpricing` module, pricing strategies, valuation/settlement events, price columns on shipments, and "SMS records received valuation as cost basis". The design is retained as a labelled appendix; adding it later is additive because it references shipments by id.
- **Added/clarified:** the three-concept org model and `LEGAL_ENTITY` scope; internal-vs-intercompany behavior (02 §8.1, 03 §4.7); SMS additive schema with unit-per-lot receipt (03 §4.8); `ENTITY_MISMATCH` reconciliation flag.
- **Verified in repo:** `stock_unit.manufacturer_serial` is nullable-unique (V10), so non-serial units are representable without changing existing columns.

## 4. Remaining assumptions

| # | Assumption | If wrong |
|---|---|---|
| A1' | Entity codes are administered consistently in PMS and SMS (each keeps its own `legal_entity` rows; they match by code). | Mismatches surface as `ENTITY_MISMATCH`; a shared directory would reduce admin effort (ADR-003 revisit). |
| A2 | Transfer type is derived from the two entities, with a permissioned override. | If free choice per shipment is wanted, drop derivation. |
| A3' | SMS units are discrete; very large received quantities (hundreds of units per line) are acceptable as individual rows. | Performance tuning (batching) or a bulk lot model later. |
| A4' | Intercompany finance follow-up is done outside the platform until the future finance phase; shipments provide the data (entity, type, items, quantities, dates). | An interim report/export may be needed — small, non-accounting. |
| A6 | Serial numbers are unique per item in PMS and globally unique in SMS; duplicates are rejected. | If vendors reuse serials per lot, include lot in the key. |
| A7 | Pallets are optional on shipments. | Pallet-mandatory dispatch changes mobile flows. |
| A8 | One shared Supabase project is acceptable; `principal_type` is set server-side, not user-editable. | Compliance may force separation; ADR-012 keeps the cost low. |
| A9 | Product-link approval sits with SMS (consumer). | Governance may prefer joint approval. |
| A10 | IDR is the only operating currency now; schema carries ISO 4217 `currency`, `reporting_currency`, `fx_rate_ref` (null while IDR). A margin across different currencies is refused (`CURRENCY_MISMATCH`) until an FX master exists (owner deferred). *Amends the earlier "no FX fields" stance (ADR-018 C1).* | FX arrives earlier than planned → build the master (additive). |
| A11 | The small calls in ADR-018 §17 (reserved-unit cost first; "assembled" = PMS BOM assembly, not SMS bundles; installment discounts reduce the product component; 7-day approval validity) hold. | Wrong reading changes price-approval inputs, not the cost-ownership model. |
| A12 | FX is deferred; Finance owns policy and rate approval, SMS holds the authoritative master, PMS consumes read-only and optionally; mixed-currency calculations are rejected. | Earlier FX need → build the master (fields already exist). |

## 5. Trade-offs, stated plainly

1. **Shared auth pool vs separation.** Simpler now; larger blast radius and a token-misuse bug class. Mitigated by mandatory checks/tests; reversible by configuration.
2. **Tracking flexibility vs complexity.** More tables and edge cases (missing/duplicate serials, multi-lot pallets). Mismatch table + quarantine states instead of silent fixes.
3. **SMS creating its own records vs convenience.** Data exists in two places; source-trace fields and reconciliation are the price of independent ownership.
4. **Unit-per-lot in SMS vs bulk lots.** Consistent with SMS's discrete-unit model and avoids a large SMS redesign now; costs many rows for big shipments and no quantity-level lot view in SMS. Lot queries still work via `external_lot_no`.
5. **Legal entity now vs later.** One extra master and FK now, versus retrofitting every shipment, scope and report later. It is not multi-tenancy.
6. **Deferring valuation/settlement vs building it now.** Avoids a half-built accounting/tax subsystem and keeps focus on physical flow; intercompany transfers carry no financial support until the future phase, so finance must follow up manually. The future layer is designed to be additive, so the deferral should not force rework of inventory or shipment tables.
7. **Intercompany as an operational flag only.** It adds governance (permission, acknowledgement, reporting) without financial meaning; the risk is users expecting more from the flag than it does — mitigated by documentation and UI wording.
9. **Persisted margin records vs margin derived on read.** More storage, an adjustment chain and a restatement job, in exchange for historical reports that never change silently when price, discount or cost is corrected.
8. **Duplicated cost numbers (PMS master + SMS snapshots) vs SMS recomputation.** Two places hold the numbers, so reconciliation and immutability rules are mandatory; the benefit is that SMS carries no manufacturing logic and past margins are reproducible. Margin for manufactured goods waits on finalized PMS cost.

## 6. Next steps

1. Confirm remaining assumptions (A1', A4' matter most) and the initial legal-entity set.
2. Approve the doc set; start Phase 0 (contracts skeleton, entity structure, label standard) and Phase 1 scaffolding.
3. Optionally schedule SMS Tier-1 hardening (doc 05) independently.
