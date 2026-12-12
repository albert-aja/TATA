# 02 — Proposed Architecture (Step 2)

> Status: Draft for approval · Date: 2026-12-11 · Depends on: [01-assessment.md](01-assessment.md)
> Decisions already agreed with the product owner: Option A (shared login, local ownership); PMS standalone first, SMS integration later; single company group (no multi-company tenancy).

## 1. Platform overview

```
                         ┌──────────────────────────┐
                         │      Supabase Auth       │  identity only: sub, iss, aud, principal_type
                         └────────────┬─────────────┘
              JWT (identity only)     │      JWT (identity only)
        ┌─────────────────────────────┴───────────────────────────────┐
        ▼                                                             ▼
┌────────────────────────────────┐                     ┌────────────────────────────────┐
│ SMS  (existing)                │                     │ PMS  (new, standalone)         │
│ sms-web · workerapp-mobile     │                     │ pms-web · pms-mobile (Flutter) │
│ ecommerce-web/mobile           │                     │                                │
│ ┌────────────────────────────┐ │                     │ ┌────────────────────────────┐ │
│ │ core-backend (monolith)    │ │                     │ │ pms-backend (monolith)     │ │
│ │ + Fleet + Storefront       │ │                     │ │ modular, own packages      │ │
│ └─────────────┬──────────────┘ │                     │ └─────────────┬──────────────┘ │
│               ▼                │                     │               ▼                │
│        SMS PostgreSQL          │                     │        PMS PostgreSQL          │
│        (+ Redis)               │                     │        (no Redis required)     │
└───────────────┬────────────────┘                     └───────────────┬────────────────┘
                │          OPTIONAL, explicitly enabled per partner    │
                └──── sync REST (queries/validation) + async events ───┘
                      outbox ─► HTTPS delivery ─► inbox (idempotent)
                      contracts/ (OpenAPI + JSON Schema) is the only shared artifact
```

Principles: two deployables, two databases, no shared runtime code, no shared tables, integration off by default, each side fully functional if the other is down or absent.

## 2. SMS and PMS boundaries

| | SMS owns | PMS owns |
|---|---|---|
| Locations | Stores, showrooms, retail warehouses | Factories, factory warehouses, bins, workstations |
| Products | Commercial products/variants, price, promotions, e-commerce content, serial/warranty | Items: raw material, packaging, semi-finished, finished good; BOMs; routings |
| Inventory | Serialized `stock_unit`, store stock | Lot/pallet/bin quantity ledger: RM, WIP, FG, rejected, scrap, packaging |
| Documents | Sales, purchase from external suppliers, delivery notes, installment, payroll… | PO for materials, goods receipt, work orders, issues, outputs, inspections, shipments |
| People | Employee (HR, payroll, attendance) | Staff profile (lean) + role grants + scope grants |
| Cross-cutting | Own approvals, audit, numbering, notifications | Own approvals, audit, numbering, notifications |

Anything that crosses the line is a **contract** (doc 03). There is no "shared service" with business logic.

## 3. Backend structure

### 3.1 SMS
**Unchanged** for PMS Phases 1–5. Later (Phase 6) it gains a bounded `integration` package: outbox, inbox, partner config, product/location link, shipment receipt. No other package is allowed to reference it.

### 3.2 PMS (`pms-backend`, new)
Same stack as SMS: Java 21, Spring Boot 4.1, JPA/Hibernate, Flyway, Testcontainers, springdoc. A **modular monolith** with package-per-module (`com.pms.<module>`), each exposing a small service interface and domain events; enforced by ArchUnit (or Spring Modulith) tests.

```
com.pms
├─ platform        identity (JWT→profile), scope guard, audit, numbering, outbox, inbox, errors
├─ org             organization(1 row), factory, warehouse, bin, workstation
├─ item            item master, categories, UoM + conversions, supplier-item
├─ procurement     supplier, purchase order, goods receipt (material inbound)
├─ inventory       lots, pallets, ledger, balances, reservation, putaway, transfer, adjustment, count
├─ bom             BOM header, versions, lines, effectivity, approval
├─ routing         routing, versions, operations, workstation assignment
├─ planning        production plan, (later: MRP, capacity, scheduling)
├─ workorder       work order, operations, material requirements, status machine
├─ execution       material issue/return, consumption, output, scrap, progress (mobile-facing)
├─ quality         plans, checklists, inspections, defects, NCR/rework
├─ costing         standard cost, actual cost, WO cost roll-up
├─ reporting       read models, dashboards, exports
└─ integration     (Phase 6) partner config, product link, shipment, delivery worker — optional, off by default
```

Dependency rules (checked by tests):
- `platform` and `org`, `item` are leaf-ish foundations; every module may depend on them.
- `workorder → bom, routing, item, inventory(service API)`; `execution → workorder, inventory`; `costing → inventory ledger events, workorder`; `reporting → read-only on any`.
- Cross-module calls go through service interfaces or domain events — never through another module's repository/entity.
- `integration` may depend inward; **nothing depends on `integration`**. Removing the package must leave PMS compiling and fully working. This is how "standalone" is enforced in code, not just in policy.

### 3.3 Why not microservices (ADR-005)
Per your guideline: one PMS deployable. Module seams (own tables, interface-only access) keep extraction possible later (likely candidates: `reporting`, `integration`). A broker, API gateway or separate identity service is not needed at this scale.

## 4. Database ownership

- **SMS DB** — unchanged; owned only by `core-backend`.
- **PMS DB** — separate PostgreSQL instance in all environments (separate compose service, credentials and backup). Owned only by `pms-backend`.
- **Within PMS**, one schema per module (`org`, `item`, `inv`, `bom`, `wo`, `qc`, `cost`, `proc`, `integ`, `audit`, `iam`). Rule: FKs only within a schema, plus references to `org.*` and `item.*` reference data; across other modules use id columns validated by the owning service. This keeps modules extractable (doc 04).
- No cross-system FK, view, dblink, FDW or shared credentials. CI check greps PMS migrations for `sms_`/foreign-server references; infrastructure ensures PMS credentials cannot even connect to the SMS DB.
- Redis: SMS keeps it. PMS MVP uses Postgres for numbering and idempotency; Redis optional later for cache only.

## 5. Shared capabilities — what is shared and what is not

| Capability | Decision | Rationale |
|---|---|---|
| Authentication | **Shared** (Supabase Auth) | Same person, one login, one MFA/password policy. |
| Identity claim set | Shared **contract**: `sub`, `iss`, `aud`, `email`, `principal_type=staff` | Identity only; no roles/permissions. |
| Organization name/ID | Shared **config value** (`ORG_ID`) in both systems | Single company group; no org service needed. |
| Employee profile | **Independent** per system | A manufacturer may have no SMS; PMS must not read SMS HR data. |
| Roles/permissions/scopes | **Independent** | Different domains, different roles; identity in one ≠ access in other. |
| Locations | **Independent** (stores in SMS, factories in PMS), linked only by integration config | |
| Product master | **Independent** (ADR-004) | |
| Manufacturing cost | **PMS owns; SMS read-only immutable snapshots** (ADR-018) | One source of truth; SMS holds no manufacturing logic. Purchase cost stays SMS-owned. |
| Integration management | Each side owns its half; contracts shared as files | |
| Technical utilities | Copy small code; shared package only after stabilizing (ADR-006) | Avoid a runtime/version coupling. |

## 6. Identity, authentication and authorization (Option A in detail)

**JWT** (Supabase-issued) used by both systems contains identity only:
`sub` (= `auth_user_id`), `iss`, `aud`, `exp`, `email`, and a custom `app_metadata.principal_type` of `staff` or `customer`. **No** role, permission, store, factory or tenant claims.

Each backend, per request:
1. Validate signature (JWKS), `iss`, `exp`, and that `aud` includes that system's audience (`sms` or `pms`) — or, if a single Supabase audience is used, require the principal type claim.
2. Reject `principal_type != staff`.
3. Load the **local** staff profile by `auth_user_id`. **None → 401/403.** (SMS already behaves this way; PMS replicates.)
4. Load local role grants and scope grants → build principal. Authorities are derived from local DB each request (cache with short TTL later), so revocation is immediate and independent per system.

Properties required by the product owner and how they hold:
- *Identity in one system never grants access to the other*: access exists only if a local profile + grant exists.
- *Different roles per system*: separate tables.
- *Backend enforcement*: the scope guard is in the service/data layer (§9), not in menus.

Provisioning: an admin in PMS creates a staff profile and **binds** it to a Supabase user via an explicit invite (Supabase admin API returns `auth_user_id`) — not by auto-matching email on first login (account-takeover risk). Deactivating a profile in either system blocks only that system; Supabase-level disable blocks both.

**Decision (product owner): one Supabase Auth project initially**, shared by staff and customers. Authentication identity does not imply authorization; SMS, PMS and E-commerce each keep their own business profile (employee/staff profile, customer profile). The `principal_type` + local-profile checks are therefore **mandatory**, not optional hardening.

**Keeping separate identity infrastructure possible later (ADR-012):**
- Each backend reads its trusted identity configuration from properties as a *list* of issuers (`issuer`, `jwks_uri`, `audience`, allowed `principal_type`s), not a hard-coded single Supabase URL. Adding a second issuer (e.g. a staff-only pool, or another IdP such as Entra ID/Keycloak) is then configuration.
- Business code never reads Supabase-specific claims; it uses an `AuthenticatedIdentity(subject, issuer, principalType, email)` produced by one adapter class per backend. The local profile key is `(issuer, subject)`; today `issuer` is constant, so `auth_user_id` remains the practical key, but the column pair avoids a migration later.
- No system stores or depends on Supabase-only features for authorization (no RLS on Supabase tables, no custom claims for roles).
- Moving customers out later = new issuer for the storefront chain only; staff tokens and PMS are untouched.
- The residual risk of a shared pool (a customer token being presented to a staff API) is handled by the three checks above plus tests that present a valid customer token to PMS and SMS staff endpoints and expect 401/403.

## 7. Integration architecture (summary; details in doc 03)

- Off by default: no PMS code path requires SMS; no `integration` config → module is inert.
- **Sync REST** for queries/validation/commands needing an immediate answer (e.g. resolve a store, validate a product link, fetch shipment status).
- **Async events** via transactional outbox → HTTPS delivery with retry/backoff/dead-letter → receiver inbox with idempotency.
- Versioned, schema-validated payloads; service-to-service credentials separate from user tokens; every delivery audited.

## 8. Organization and location hierarchy

Three distinct concepts (ADR-015) — never collapsed into one another:

| Concept | Meaning | Owned by |
|---|---|---|
| **Organization** | The company group. Top of the hierarchy; owns configuration and cross-entity reporting. Not a legal/accounting party. | Config value `ORG_ID` in both systems (single group; no tenant machinery) |
| **Legal Entity** | A contracting/owning party that holds title to goods and (in a future phase) is the unit of accounting. An organization has **1..n**. | Master data kept by each system (PMS `org.legal_entity`, SMS `legal_entity`), linked only by shared codes/refs |
| **Operating Location** | Where work physically happens: Store (SMS), Factory → Warehouse → Bin and Workstation (PMS). | SMS (stores), PMS (factories …) |

```
Organization (1 company group)
 ├─ Legal Entity A ──┬─ Factory F1 (PMS) ─ Warehouse ─ Bin ; Workstation
 │                   ├─ Factory F2 (PMS)
 │                   └─ Store S1   (SMS)
 └─ Legal Entity B ──┬─ Store S2, S3 (SMS)
                     └─ Factory F3 (PMS)
```
Rules: every factory and every store belongs to **exactly one** legal entity; one legal entity may own many factories and stores; an entity is not required to own both kinds. Business Unit (RETAIL / MANUFACTURING) is a reporting grouping of locations, not a fourth structural level. The initial deployment may configure a **single** legal entity (all locations point at it); no code, table or contract may assume that there is only one.

- PMS stores `organization` as a single row, `org.legal_entity` rows, and `factory.legal_entity_id` (NOT NULL). SMS gets a matching `legal_entity` table and `store.legal_entity_id` only in the integration phase (additive migration, backfilled with one default entity).
- **Scopes:** a PMS location scope is `FACTORY` or `WAREHOUSE`; `LEGAL_ENTITY` means all factories of that entity; `ORG` means all factories (HQ). Cross-entity access requires an explicit grant.
- SMS keeps its `store` untouched in current phases. A factory and a store are linked only by an optional **location link** in the integration layer.
- A shared item master does **not** imply shared stock: stock balance is always keyed by (warehouse/bin, item, lot, status), visible only to staff whose scope covers that warehouse.

### 8.1 Internal versus intercompany transfers

The legal-entity relationship of sender and receiver classifies every shipment (`transfer_type`); the *physical* process is identical, what differs is governance and, in a future phase, finance:

| | Same legal entity | Different legal entities (intercompany) | Outside the organization |
|---|---|---|---|
| Type | `INTERNAL_SAME_ENTITY` | `INTERCOMPANY` | `EXTERNAL_SALE` |
| Title to goods | unchanged | passes from sender's entity to receiver's entity at goods receipt | passes per commercial terms (outside platform) |
| **Current phase** | standard shipment/receipt | + dedicated dispatch permission, receiver acknowledges entity, labelled/reportable as intercompany | standard dispatch to a ship-to party |
| **Future phase** | optional valuation for management reporting; no invoice required | valuation per configurable pricing rule; settlement (internal charge or intercompany invoice); tax | invoice/tax via accounting integration |

Details and the exact boundary of what is built now: [03 §4.7](03-integration-contracts.md).

## 9. Role and permission model (PMS)

Three layers, all evaluated server-side:

1. **Permission** — `RESOURCE_ACTION` codes, e.g. `WO_CREATE`, `WO_RELEASE`, `INV_ADJUST`, `BOM_APPROVE`, `QC_INSPECT`, `SHIPMENT_DISPATCH`.
2. **Role** — named bundle of permissions (Factory Manager, Warehouse Operator, QC Inspector, Production Planner, Cost Accountant, HQ Viewer…). Roles are data, editable per deployment.
3. **Scope grant** — `(staff_profile, role, scope_type, scope_id, valid_from/to, granted_by)` where `scope_type ∈ {ORG, LEGAL_ENTITY, FACTORY, WAREHOUSE}`. A staff member can hold several grants (e.g. Operator @ Factory A, Viewer @ Factory B = explicit cross-location access).

Enforcement design:
- `ScopeContext` built per request from grants: `Set<permission → Set<scopeId>>`.
- Method guard: `@PreAuthorize("@scope.can('WO_RELEASE', #factoryId)")` for command endpoints.
- **Data-layer guard** (the important one): every repository query for scoped aggregates takes the allowed scope set (Spring Data `Specification` helper `ScopedSpec.inScope(ctx)`); list endpoints cannot be written without it. ArchUnit test: scoped entities may only be fetched through scope-aware repository methods.
- ID-based fetches (`GET /work-orders/{id}`) verify the entity's factory against the context → 404 (not 403) for out-of-scope to avoid existence leaks.
- Optional defense in depth: Postgres RLS using a per-transaction `SET LOCAL app.scope_ids`. Recommended for `inv.*` (highest risk). Decision deferred to Phase 2; trade-off is test/ops complexity.
- Mandatory negative tests: for each scoped endpoint, a user from Factory B gets empty/404 on Factory A data. Part of the definition of done.
- Audit: grant changes, cross-location access, adjustments, approvals, dispatches.

## 10. Web and mobile structure

### Production Web (`pms-web`)
React 19 + TypeScript + Vite + MUI (same as `sms-web`, forking its shell: layout, protected routes, command palette, bulk actions, i18n, Vitest). Feature folders mirror backend modules: `items`, `boms`, `planning`, `work-orders`, `routing`, `workstations`, `warehouse`, `quality`, `costing`, `reports`, `admin` (factories, staff, roles, scopes). Location selector in the header drives the *requested* scope; the backend decides what is *allowed*.

### Production Mobile (`pms-mobile`, Flutter)
New app (not a flavor of `workerapp-mobile`: different users, scope model, release cadence, offline data). Reuse design from worker app cores: `network`, `offline`, `security`, `storage`, `hardware`. Feature folders: `warehouse` (receive, putaway, transfer, issue, return, count, dispatch), `production` (work orders, start/complete, consume, output, defects), `quality` (inspection checklist, photos, rework), `logistics` (staging, pallets, loading verification, dispatch docs).

Cross-cutting mobile decisions:
- **Offline**: local encrypted DB (SQLCipher/drift) + operation queue; every queued command has a client-generated `command_id` (UUID) → server idempotency key. Server is authoritative; conflicts return explicit business errors (e.g. insufficient stock), never silent overwrite.
- **Scanning**: camera + hardware scanner (Zebra DataWedge intent); GS1-style labels (SSCC for pallets, GTIN, lot).
- **Label printing**: server renders ZPL/PDF for pallet/lot labels; mobile sends to Bluetooth printer or prints via server queue. Printer abstraction behind one interface.
- **Secure storage**: tokens in Keystore/Keychain; local DB encrypted; wipe on logout/deactivation.

## 11. Deployment architecture

| Component | Deployable | Notes |
|---|---|---|
| core-backend | existing container | unchanged |
| pms-backend | new container (same Dockerfile pattern) | own env vars, own DB URL |
| sms-postgres / pms-postgres | two separate instances | different credentials/volumes; **never** same DB or schema |
| pms-web | static build + nginx (same pattern as `sms-web`) | |
| pms-mobile | Flutter app store / MDM distribution | |
| Supabase | shared project (staff) — ideally separate from customer project | |
| contracts/ | repo folder (OpenAPI, JSON Schema) | validated in both CIs |

Local ports: `pms-postgres` 5433, `pms-backend` 8081, `pms-web` 5174 (SMS uses 5432 / 8080 / 5173). Independent CI/CD pipelines per backend; migrations run only against their own DB. A customer can deploy SMS only, PMS only, or both; enabling integration is a configuration step (partner record + credentials), not a code change. Local dev: PMS has its **own** `PMS/docker-compose.yml` (`pms-postgres`, `pms-backend`, `pms-web`); `SMS/docker-compose.yml` is never edited for PMS.

Repository layout (monorepo; the repo root folder will be renamed to the company name — `<root>` below):
```
<root>/
├─ SMS/                       the existing system, moved here unchanged (done)
│  ├─ core-backend/           Spring Boot monolith (incl. Fleet + storefront API)
│  ├─ sms-web/  workerapp-mobile/  ecommerce-web/  ecommerce-mobile/
│  ├─ docker-compose.yml  .env.example  RUN.md  about_project.md
├─ PMS/                       new system (README placeholder only until Phase 1)
│  ├─ pms-backend/  pms-web/  pms-mobile/   (created in Phase 1/2)
│  └─ docker-compose.yml      own Postgres + backend + web; never shares a DB with SMS
├─ contracts/                 OpenAPI + event JSON Schemas (spec only, the only shared artifact)
└─ docs/                      architecture/ (this set) + infrastructure_setup_guide.md
```
Rules: nothing under `SMS/` may import from `PMS/` or vice versa; each folder builds, tests and deploys on its own; shared specs live only in `contracts/`. Monorepo vs repo-per-system: monorepo for now (single team, shared contracts, atomic doc/contract changes); the strict folder boundaries make a later split mechanical (`git subtree split`/filter-repo).

## 12. Architectural decision records

| ADR | Decision | Alternatives rejected | Key trade-off |
|---|---|---|---|
| 001 | Two backends, two databases; PMS standalone first | PMS as module/schema in `core-backend` | Cost of duplicate foundations vs strict ownership, independent deploy/sale. Accepted. |
| 002 | One Supabase Auth project (staff + customers) for now; JWT identity-only with `principal_type`; local profile required in every system | Roles in JWT claims; central authorization service; separate staff pool immediately | Per-system admin work and a shared-pool token-misuse risk (mitigated by mandatory checks + tests) vs zero runtime coupling, simplest operations, instant independent revocation. |
| 003 | Staff profiles independent; no org/directory service now | Platform directory service (Option B) | Double data entry vs no third service. Revisit if admin effort becomes painful; design keeps `auth_user_id` as the stable key so a directory can be added later. |
| 004 | Independent product catalogs + many-to-many `product_link` owned by the consuming side | Shared product master service; PMS reading SMS catalog | Mapping effort vs autonomy; avoids forcing retail attributes on manufacturing items and vice versa. |
| 005 | One PMS deployable (modular monolith) | Microservices per domain | Simplicity vs scale granularity. |
| 006 | Copy small utilities; extract shared package only after ≥3 stable duplicated pieces | Day-one shared library | Duplication vs version coupling. |
| 007 | PMS numbering in Postgres sequences per (factory, doc type, year) | Redis counters as in SMS | Slight contention vs no Redis dependency, transactional rollback safety. |
| 008 | Quantity-based, append-only inventory ledger (lot/pallet/bin) | Reuse SMS serialized `stock_unit` | More complex vs fits bulk/lot/WIP reality. |
| 009 | Shipment-based factory→store transfer with separate ledgers and reconciliation | Shared stock record, or "internal sale/PO" fiction | Reconciliation work vs no accidental merge of inventories. |
| 010 | Outbox + inbox + HTTPS delivery, no message broker initially | Kafka/RabbitMQ now | Latency/throughput limits vs operational simplicity. Broker can slot behind the same outbox later. |
| 011 | Scope enforced in data layer (+ optional RLS) | Controller-level checks only | Developer discipline/tests vs real isolation. |
| 012 | Identity provider abstraction: multi-issuer config, `AuthenticatedIdentity` adapter, profile key `(issuer, subject)` | Hard-wire Supabase everywhere | Small up-front indirection vs painless future split or IdP change. |
| 013 | Tracking is configurable per item/SKU on three independent axes: serial, lot/batch, and pallet (logistics, not an item property); PMS→SMS preserves all references and SMS creates its own records with source-trace fields | One tracking mode per item; SMS adopting PMS records; ignoring pallets | More tables and mismatch rules vs full traceability and configurability. |
| 014 | Transfers separate three layers: physical movement, valuation, financial settlement. **Current phase builds only the physical layer** plus operational classification (`transfer_type`, legal-entity refs). Valuation/pricing rules/settlement/tax/invoices/postings are documented future work | Build a pricing engine and settlement now; one "transfer price" field | Deferring avoids a half-built accounting/tax subsystem; cost is that finance follow-up of intercompany transfers is manual until the future phase. Design keeps the future layer additive (references shipments by id; optional event fields). |
| 015 | Organization, Legal Entity and Operating Location are distinct; every store/factory belongs to exactly one legal entity; 1..n entities supported from day one even if one is configured | Entity = organization; entity = location; single-entity assumption | Extra master and FK now vs no retrofit when a second entity appears. Not multi-tenancy: no data isolation by entity unless a scope grant says so. |
| 016 | Monorepo with system-level folders: `SMS/`, `PMS/`, shared `contracts/` and `docs/` at the root; SMS moved into `SMS/` as a path-only change | Flat root with `pms-*` beside existing folders; repo per system | One-time move of existing paths (all relative refs moved together; compose config and backend compile verified) vs a layout that mirrors the architecture and makes ownership obvious. |
| 017 | **No Postgres row-level security for `inv.*` in Phase 2.** Scope is enforced in the inventory service layer (per-warehouse `INV_*` permissions, scope filters inside every SQL query), backed by `InventoryIsolationIT` (a matrix over every inventory endpoint that must be extended with each new endpoint) and ArchUnit rules (only the inventory module touches `inv.*`; it uses only the public item API). Revisit with a spike before the pilot (Phase 5) | RLS with `SET LOCAL app.scope` per transaction | Defence in depth vs. complexity: RLS needs session variables through the connection pool and complicates Flyway/Testcontainers. Risk: a new query with a bug bypasses scope — mitigated by the mandatory matrix test. |
| 018 | **Manufacturing cost is owned by PMS** (standard, actual, variance, history, per factory/legal entity); SMS keeps immutable read-only snapshots and derives margin; purchase cost, standard cost, actual cost, inventory valuation cost, transfer price and retail price are six distinct concepts. Full record: [adr/ADR-018](adr/ADR-018-manufacturing-cost-ownership.md) | SMS owning or co-owning cost; cost on shipment lines; one mutable cost column | A cost integration surface and mandatory reconciliation vs one source of truth, reproducible margins and an accounting-ready (not accounting-built) model. Amends the cost aspect of ADR-014 without reopening valuation/settlement. |
| 019 | **Idempotency is a platform rule, not a per-module choice.** One canonical mechanism: the `Idempotency-Key` HTTP header (UUID); the mobile `command_id` is the same value. Scope `(operation, key)`, full-payload fingerprint (reuse with a different payload = 409), stored-response replay, 90-day key retention, stock-affecting endpoints reject a missing key (400). Document-bound `command_id` columns stay (2c1 pattern); other operations use a central table. Details and endpoint inventory: doc 08 §1 | Per-endpoint ad hoc handling; body-field `command_id`; relying on ledger natural keys only | A key store and a little code per endpoint vs safe retries, offline queue and no double documents. |
