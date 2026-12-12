# 01 — Repository Assessment (Phase 1)

> Status: Draft for approval · Date: 2026-12-11 · Scope: `C:\D\Project\SMS` at commit `4b8f429` (v1.2.0)
> Path note: this assessment was written when the SMS projects sat at the repo root. They now live under `SMS/` (e.g. `SMS/core-backend`, `SMS/about_project.md`); `docs/` and `contracts/` stay at the root (see 02 §11).
> Method: read-only inspection of `core-backend`, migrations V1–V46, security config, product/inventory/procurement/numbering modules, and the layout of `sms-web`, `workerapp-mobile`, `ecommerce-*`. Not every file was read; claims below cite what was actually inspected. Items marked **(verify)** need a deeper check before relying on them.

## 1. What exists today

| Area | Reality in the repo |
|---|---|
| Backend | One Spring Boot 4.1 / Java 21 **modular monolith** (`core-backend`, package `com.sms`). Packages: `foundation` (approval, document, employee, notification, numbering, role, store), `product`, `pricing`, `inventory`, `procurement`, `sales`, `delivery`, `fleet`, `finance`, `payroll`, `expense`, `repossession`, `survey`, `task`, `customer`, `reporting`, `storefront` (e-commerce). |
| Database | One PostgreSQL 16/PostGIS database, Flyway V1–V46, shared by every module including Fleet and the e-commerce storefront. |
| Auth | Supabase Auth JWT. `SupabaseJwtAuthenticationConverter` maps `sub` → `employee.auth_user_id`, then loads roles, store ids and permission codes **from the SMS database per request**. No linked employee → `BadCredentialsException`. A second filter chain (`/api/v1/storefront/**`) validates the same Supabase issuer for customers. |
| Authorization | Permission codes as authorities + `ROLE_*`; `@PreAuthorize` is used widely (≈216 matching lines, imports included). Store scope in `SmsUserPrincipal.storeIds`. |
| Org model | **`store` only** (`code`, `name`, `address`, `active`). `employee_store` is the only location assignment. No organization, business unit, warehouse or factory concept. |
| Product | `product` (family) → `product_variant`, plus `product_component`, brand, category, type. Retail-commercial oriented (pricing, promotions, e-commerce attributes hang off it). |
| Inventory | `stock_unit` = one **serialized physical item** (unique `manufacturer_serial`), `current_store_id`, `location_type` enum (WAREHOUSE, SHOWROOM, IN_TRANSIT …), `stock_movement` ledger, `component_stock` for spare parts, stocktake sessions. Code comment: "No shelf/rack/bin tracking". |
| Numbering | `DocumentNumberingService`: Redis `INCR` per (store, docType, year) → `DOC/STORECODE/MM/YYYY/NNNN`. Throws if Redis is down. |
| Audit | `BaseEntity` (id, created/updated at/by via JPA auditing) and `SecurityAuditLog`. |
| Events | Spring in-process application events. **No outbox table or publisher exists in code or migrations**, although `about_project.md` and `docs/infrastructure_setup_guide.md` describe a "Transactional Outbox Pattern (`outbox_events`)". |
| Clients | `sms-web` (React 19/Vite/TS/MUI, Vitest), `ecommerce-web` (Next.js), `workerapp-mobile` and `ecommerce-mobile` (Flutter). Worker app already has `core/offline`, `core/hardware`, `core/security`, `core/storage`, `features/inventory`. |
| Tests/ops | JUnit 5 + Testcontainers, `FlywayMigrationValidationTest`, `scripts/verify_migrations.ps1`, Docker compose (Postgres, Redis, services). |

## 2. Reusable components (copy the pattern; do not share runtime)

| Component | Reuse for PMS | How |
|---|---|---|
| `BaseEntity` + auditing | Yes | Re-implement identically in PMS (tiny; not worth a shared jar yet — see ADR-006). |
| `GlobalExceptionHandler`, `BusinessRuleException`, `ApiError` | Yes | Same error contract so clients behave alike. |
| Permission-code authorities + DB-backed role resolution | Yes (pattern) | PMS owns its own `role`/`permission` tables. |
| Supabase JWT validation (JWKS) | Yes | Same issuer, PMS-specific audience check. |
| Approval engine (`foundation/approval`) | Pattern only | Used for PO / BOM approval / adjustments in PMS; re-model locally, do not call SMS. |
| Document/notification foundation | Pattern only | |
| Stocktake session / variance workflow | Concept | Inform PMS count sessions, with bin- and lot-level granularity. |
| `stock_movement` append-only ledger idea | Concept | PMS ledger is quantity-based, lot/pallet/bin-aware (see doc 04). |
| Flyway + Testcontainers + migration verification | Yes | Identical practice, separate migration history. |
| Worker app offline/hardware/security/storage cores | Yes (extract, don't couple) | PMS Mobile starts from these modules' *design*; copy into a new Flutter app, then consider a shared Dart package once stable. |
| Web shell (`AppLayout`, `ProtectedRoute`, `CommandPalette`, bulk-action components, i18n) | Yes | Fork the shell for Production Web. |

## 3. Architectural limitations (for the multi-system goal)

1. **Single tenant, single location concept.** There is no `organization`, no business-unit split and no factory/warehouse. Every location-ish rule is "store". PMS cannot reuse `store` without polluting SMS semantics. *Decision: PMS gets its own location model (doc 02 §8).*
2. **Store-scope enforcement is thin.** `hasStore`/`storeIds()` appear in only 4 files (`DeliveryOrderController`, `DeliveryRescheduleService`, `StocktakeController`, `SmsUserPrincipal`). Most endpoints rely on role permissions, not row-level location scope. Fine for a single company where most staff are trusted; **not** acceptable as the model for "Factory A sees Factory A only". PMS must enforce scope by construction (doc 02 §9). SMS has a pre-existing gap worth fixing independently **(verify per-endpoint)**.
3. **Identity is coupled to the SMS employee table.** Roles and scope load via `employee` joins. Nothing wrong for SMS alone, but it means "identity" and "SMS business data" are one thing. PMS must not read it.
4. **One Supabase project serves staff and customers.** A customer token is a valid JWT for the same issuer. SMS is safe today because staff chain requires a linked `employee`, but PMS must also (a) require a local staff profile and (b) check an explicit principal-type claim, otherwise a leaked customer token reaches PMS's filter logic. (ADR-002.)
5. **Outbox is documented but not implemented.** The integration reliability pattern (outbox, retry, idempotency, versioned events) must be built from zero. Treat the documentation claim as aspirational.
6. **Document numbering depends on Redis and store codes.** Factories/warehouses need a location-neutral scheme and PMS should not need Redis for correctness in its MVP (DB sequences instead).
7. **Inventory model is serialized-unit only.** Raw materials, WIP, lots, pallets, bins and UoM conversion do not fit `stock_unit`. PMS needs a quantity-based ledger. This is also a *future SMS limitation* for receiving non-serialized factory goods (§6).
8. **CORS is `allowedOriginPatterns("*")` with credentials**, and `/api/documents/print/**` is `permitAll`. Not blockers for this work but PMS must not copy them (verify intent for SMS).
9. **Everything shares one deployable and one DB** (SMS, Fleet, storefront). Any "shared" PMS service must come from outside this monolith.

## 4. Coupling & database-ownership concerns

- `core-backend` is one transaction domain: Fleet, storefront, payroll and inventory FK into each other. **We do not split it.** Not in scope, and would risk breaking SMS/Fleet/E-commerce.
- PMS must have zero FKs, views, dblinks or foreign data wrappers into the SMS database. Enforced by separate Postgres instances/databases, separate credentials, and a CI check that PMS migrations contain no references to `sms` objects.
- The only legitimate shared artifacts are **specifications**: OpenAPI files and event JSON Schemas under `contracts/`. Sharing a spec is not sharing runtime.
- Employee master: SMS has HR/payroll depth on `employee`. PMS keeps a **lean `staff_profile`** (name, contact, status, auth link, scopes). No duplication of payroll/HR data; if a company wants a single HR master later, that is a separate "directory" decision (ADR-003 keeps this open).

## 5. Security & authorization gaps to close for PMS

| Gap | PMS requirement |
|---|---|
| Location scope not systematically enforced | Mandatory scope check in the data-access layer, not controllers; negative tests per endpoint. |
| No explicit cross-location access model | `staff_scope_grant` with explicit scope type + expiry; auditable. |
| JWT not constrained to principal type/audience | Validate `iss`, `aud`, principal-type claim; reject customers. |
| Service-to-service auth undefined | Dedicated service credentials per integration partner, signed requests, separate from Supabase user tokens (doc 03 §6). |
| Audit coverage uneven | Append-only audit for orders, inventory docs, BOM approvals, scope changes, integration deliveries. |

## 6. Integration requirements (for later phase)

- SMS must be able to **receive finished goods by quantity/lot without serials** or accept serial lists from PMS. Current `ReceiveStockUnitRequest` creates serialized units; a lot/quantity-receipt path (or "generate N units on receipt") is an SMS change, scheduled in roadmap Phase 6, *not now*.
- SMS needs an **outbox + inbox** implementation (new) and an integration-config table before it can emit/consume events.
- SMS needs a `pms_product_link` and `pms_location_link` mapping, owned by SMS.
- SMS `Supplier`/`PurchaseOrder` are retailer-to-supplier; a factory is *not* modelled as an SMS supplier by default. A factory-to-store shipment is a different document (`inbound_shipment`), not a PO, unless the business chooses "internal PO" semantics.

### 6b. Cost (added with ADR-018)
- SMS holds purchase cost only (`purchase_order_item.unit_cost`, V11); `stock_unit` has no cost and there is no COGS. Manufactured goods need cost snapshots from PMS (doc 03 §4.9) and a per-unit cost-basis read model; both are additive.
- The business is now **buy + make + sell**, so one variant can have purchased and manufactured units; cost is attached per unit by origin.
- PMS `item.standard_cost` (V5) is a single-number placeholder superseded by `cost.standard_cost_*` (doc 04 §10).

## 7. Reuse / extend / keep independent

| Keep independent (do not touch) | Extend later (integration phase only) | Reuse as pattern in PMS |
|---|---|---|
| Fleet module, storefront, payroll, pricing, repossession, survey | SMS inventory (lot receipt), SMS outbox/inbox, SMS integration config, SMS product/location link | Auditing, error contract, approvals, stocktake concept, Flyway/Testcontainers, offline mobile cores, web shell |

**No breaking change to SMS, Fleet or E-commerce is needed for PMS Phases 1–5.**
