# Platform Architecture — SMS + PMS

Architecture set for introducing the Production Management System (PMS) next to the existing Store Management System (SMS). Status: **draft for approval**. Date: 2026-12-11.

| Doc | Content |
|---|---|
| [01-assessment.md](01-assessment.md) | Step 1 — what the repo really contains, reuse, limits, gaps |
| [02-architecture.md](02-architecture.md) | Step 2 — boundaries, backend, identity/authorization, scope, web/mobile, deployment, ADRs |
| [03-integration-contracts.md](03-integration-contracts.md) | Optional SMS⇄PMS integration: product linking, shipments, events, idempotency, reconciliation |
| [04-pms-database-design.md](04-pms-database-design.md) | Step 3 — PMS schema by domain, ownership, ledgers |
| [05-roadmap-and-base-code-plan.md](05-roadmap-and-base-code-plan.md) | Steps 4–5 — original roadmap, base-code changes, risks (roadmap superseded by doc 14) |
| [06-decisions-assumptions-tradeoffs.md](06-decisions-assumptions-tradeoffs.md) | Product-owner decisions, current-phase vs future scope, remaining assumptions, trade-offs |
| [adr/ADR-018-manufacturing-cost-ownership.md](adr/ADR-018-manufacturing-cost-ownership.md) | Manufacturing cost ownership, SMS snapshots, buy+make+sell, accounting readiness, dependencies |
| [07-gap-review.md](07-gap-review.md) | Gap assessment with evidence, document reconciliation, open-decisions register, change classification |
| [08-platform-standards.md](08-platform-standards.md) | Idempotency standard, API conventions, event envelope rules, mobile offline conflict handling |
| [09-approval-foundation.md](09-approval-foundation.md) | Shared approval model, API, document integration |
| [10-operational-capabilities.md](10-operational-capabilities.md) | Notifications, reorder and expiry, returns and recall, downtime/OEE data, shop-floor terminals |
| [11-non-functional-and-security.md](11-non-functional-and-security.md) | Targets, backup/DR, environments and release, security validation |
| [12-go-live-and-pilot.md](12-go-live-and-pilot.md) | Imports, opening stock, UAT, cutover, rollback, pilot inputs |
| [13-hardware-and-labels.md](13-hardware-and-labels.md) | Barcode, label, printer, scanner, terminal recommendations |
| [14-revised-roadmap.md](14-revised-roadmap.md) | **Plan of record:** status vocabulary, A/B/C/D roadmap with dependencies and acceptance criteria |

## Decisions in one page

1. **Two systems, two backends, two databases.** SMS unchanged; PMS new and standalone.
2. **Shared login, local ownership.** One Supabase Auth project (staff and customers) for now, identity-only JWT (`sub`, `iss`, `aud`, `principal_type`). Each system owns its profiles, roles, permissions and location scopes; identity in one grants nothing in the other. Multi-issuer config keeps a future identity split cheap.
3. **Independent product catalogs.** Manufactured item (PMS) ≠ commercial variant (SMS). Many-to-many `product_link`, owned by the consuming side, with UoM ratio, scope and validity; unmapped goods are quarantined.
4. **Independent inventories.** PMS: lot/pallet/bin quantity ledger. SMS: serialized units. Factory→store movement is a **shipment**: PMS dispatch moves stock to a PMS-owned in-transit class; SMS posts only on goods receipt; variances reconcile.
4b. **Tracking:** serial, lot/batch and pallet are separate concepts, configurable per SKU; shipments preserve all references. SMS stays discrete-unit: a received lot becomes individual stock units that keep the source lot (no bulk lot inventory in SMS now).
4c. **Org model:** Organization, Legal Entity (1..n) and Operating Location (store/factory) are distinct; every location belongs to exactly one entity. **Transfers** are classified same-entity / intercompany / external sale; **current phase is physical-only** — no tax, invoices, accounting postings, valuation or settlement (documented as future).
5. **Integration is optional and asynchronous-first.** Outbox → HTTPS → inbox, idempotent, versioned, audited; sync REST for queries.
6. **PMS standalone first.** Integration code lives in an isolated, removable module and is built in Phase 6; PMS Phases 1–5 need no SMS change.
7. **Backend-enforced scope.** Organization → legal entity → factory/warehouse, plus explicit cross-location grants; enforced in the data layer with negative tests.
8. **One PMS deployable** (modular monolith), no microservices, no broker, no shared library on day one.
9. **Manufacturing cost belongs to PMS** (ADR-018, decisions closed 2026-12-12): standard (breakdown, approval lifecycle, effective-dated), actual (FINAL at WO close, adjustments as new versions) and variance live only in PMS; overhead allocation is configured per factory. SMS keeps immutable read-only snapshots, explicit cost statuses (`KNOWN`/`ESTIMATED`/`PENDING`/`UNKNOWN`, never zero) and **immutable margin records** for reproducible profitability; IDR initially with ISO 4217/FX-ready fields. Purchased goods keep SMS acquisition cost. Dedicated cost/margin permissions (OWNER only initially) are enforced in the backend. Margin-based price approval runs through a **backend-owned approval workflow** (frozen inputs, configurable gross-margin bands, revalidation) built before it is used. Valuation, transfer price and retail price stay separate concepts.

## Repository layout

```
<root>/        (to be renamed to the company name)
├─ SMS/        existing system: core-backend, sms-web, workerapp-mobile, ecommerce-web, ecommerce-mobile, compose
├─ PMS/        standalone system: pms-backend, pms-web, pms-mobile, ops, docker-compose
├─ contracts/  shared OpenAPI + event schemas (specs only)
└─ docs/       this architecture set + infrastructure guide
```

## Implementation status (verified 2026-12-16)

PMS Phases 1–6 (including 2a–2d, B4b, B4c, 3a–3e, 4a–4e, 5a–5d, 6a–6d) plus foundational items **A1** (Idempotency), **A2** (API Standards), **A3** (Event Contracts & CI validation), **A4** (Shared Approval Foundation), **A5** (Doc Reconciliation), and **A7** (Encrypted Mobile Queue) are **implemented on `main`** (`PMS/pms-backend`, `PMS/pms-web`, `PMS/pms-mobile`). Integration tests (`*IT`/`*IntegrationTest`) and `SsccTest` await Docker Desktop; physical Android device verification and Set C pilot readiness execute at deployment. The exact status of every item, with evidence, is in [14-revised-roadmap.md](14-revised-roadmap.md) §2 & §4; "Phase" always means a **delivery** phase (0–7), while documents 01–05 are analysis **steps**.
