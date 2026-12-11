# 06 — Product-Owner Decisions, Remaining Assumptions and Trade-offs

> Status: Draft · Date: 2026-12-11 · Records decisions made after the first review of docs 01–05, and where they changed those documents.

## 1. Decisions taken

| # | Decision | Applied in |
|---|---|---|
| D1 | **One Supabase Auth project** initially, shared by staff and customers. Authentication ≠ authorization. SMS, PMS and E-commerce keep their own business profiles. Each management system manages its own staff roles, permissions and location assignments. Architecture stays flexible for separate identity infrastructure later. | 02 §6, ADR-002, ADR-012; 04 `iam.staff_profile`; 05 Phase 1, security track, R7 |
| D2 | **Serial and lot/batch tracking both supported; pallet/container tracking is a separate logistics concept.** Tracking is configurable per product/SKU. PMS→SMS preserves serial, lot and pallet references; SMS creates its own inventory records with source traceability. | 02 ADR-013; 03 §4.5; 04 items/serial/pallet tables; 05 Phases 2, 3, 6 |
| D3 | **Factory→store transfers separate physical transfer, valuation and settlement.** Transfer pricing supported, internal invoice never mandatory. Transfer types: same-legal-entity, intercompany, external commercial sale. Pricing rules are configurable, no hard-coded method. | 02 ADR-014; 03 §4.7, events; 04 `org.legal_entity`, `tp` schema; 05 Phases 5, 6, 7 |

## 2. What these decisions changed

- **Identity:** the earlier recommendation to split customer and staff pools now is withdrawn. The checks that made the shared pool safe (`principal_type`, mandatory local profile, audience/issuer validation, negative tests with customer tokens) become **mandatory design requirements**. Local profile key becomes `(issuer, subject)` and issuer configuration becomes a list, so a second pool or IdP is configuration, not a rewrite.
- **Tracking model:** a single `tracking_mode` was replaced by two independent flags plus policies. Pallets are not an item property at all: they have their own tables and movement history, and a pallet can hold several lots; serials reference the pallet they currently sit on.
- **Org model:** `legal_entity` was added (a factory and a store may belong to different entities within the same group). This is **not** multi-tenancy: it exists so a transfer can be classified, not to isolate data.
- **New PMS module/schema:** `transferpricing` / `tp`. Dispatch never depends on it (`NONE` is valid).
- **SMS Phase 6 scope** grew: source-trace fields, lot reference, non-serial receipt path, inbound cost basis, per-store legal entity.

## 3. Remaining assumptions (please confirm or correct)

| # | Assumption | If wrong |
|---|---|---|
| A1 | The group has 1..n legal entities; each factory and store belongs to exactly one. | Entity-per-warehouse or shared stores would need a finer model. |
| A2 | Transfer classification is derived from the two entities, with a permissioned override. | If business wants per-shipment free choice, drop derivation. |
| A3 | SMS sells **discrete units** (appliances, furniture). Lot-tracked non-serial goods can be received as individual units carrying a lot reference. A separate quantity-based SMS lot inventory is **not** built now. | If SMS must hold bulk lot quantities (e.g. loose goods), SMS needs a quantity inventory model — a much larger SMS change. |
| A4 | Valuation is computed by the **sender (PMS)** and received by SMS as inbound cost basis; SMS may dispute via reconciliation but does not recompute. | If SMS must own valuation, add a pricing contract call before dispatch. |
| A5 | No tax calculation, invoicing or GL posting in PMS or in this phase; settlement records carry references only. | Pulls accounting (backlog H.*) forward. |
| A6 | A serial number is unique per item (per PMS) and must be globally unique in SMS; duplicates are rejected. | If vendors reuse serials per lot, uniqueness key must include lot. |
| A7 | Pallets are optional; a shipment line may exist without a pallet. | Pallet-mandatory dispatch would change mobile flows. |
| A8 | One shared Supabase project is acceptable for security/compliance; staff and customers differ only by `principal_type` claim set at account creation (not user-editable). | Compliance may force separation sooner; ADR-012 keeps cost low. |
| A9 | Product-link approval sits with the consumer side (SMS). | Governance may prefer PMS or joint approval. |
| A10 | Single currency per legal entity; cross-currency transfers are an extension. | Multi-currency affects `tp` and settlement. |

## 4. Trade-offs, stated plainly

1. **Shared auth pool vs separation.** Cheaper and simpler now; larger blast radius and a token-misuse class of bug. Accepted, mitigated by mandatory checks and tests, reversible by configuration.
2. **Tracking flexibility vs complexity.** Two flags + pallets + mismatch rules means more tables and edge cases (missing serials, duplicates, multi-lot pallets). Chosen because per-SKU configurability was required; mitigated with an explicit mismatch table and quarantine states instead of silent fixes.
3. **SMS "creates its own records" vs convenience.** Requires source-trace fields and mapping logic in SMS, and means data exists in two places. It keeps inventories independently owned and auditable; reconciliation is the price.
4. **Three-layer transfer vs a single price field.** More concepts to learn and configure, but physical movement is never blocked by finance rules and each accounting scenario (same-entity, intercompany, external) fits without code changes.
5. **Rule engine vs hard-coded cost-plus.** A strategy registry and versioned rules cost more up front than one formula; it avoids rework when finance changes policy. Mitigation: ship six simple strategies only.
6. **Sender-owned valuation vs receiver-owned.** Simple and deterministic (sender has cost data) but receivers must be able to challenge it, hence the `PRICE` variance and `valuation_adjusted` event.
7. **Legal entity in the model vs deferring it.** Adds a master and a field on shipments now, to avoid retrofitting classification and settlement later. It is not multi-tenancy.

## 5. Next steps

1. Confirm assumptions A1–A10 (A3 and A5 matter most).
2. Approve the full set; then Phase 0 (contracts skeleton, legal-entity structure, label standard) and Phase 1 scaffolding start.
3. Run SMS hardening (Tier 1 in doc 05) independently if desired.
