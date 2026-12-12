# pms-backend

Standalone Production Management System backend (Spring Boot 4.1, Java 21, PostgreSQL 16). Own database, no dependency on SMS. Architecture: `../../docs/architecture/`.

## Status — Phase 3 complete (stacked branches through `feat/pms-phase3e4-notifications`, migrations V1–V17)

Done: project scaffold, error contract (`ApiError` machine `code`s & `X-Total-Count` pagination), schemas `org`/`iam`/`audit`/`platform`/`integ`/`item`/`inv`/`proc`/`bom`/`rtg`/`wo`/`notif`, identity-only JWT with multi-issuer config and a mandatory local staff profile, scope model (`ORG` / `LEGAL_ENTITY` / `FACTORY` / `WAREHOUSE`) enforced in queries, org and staff-admin APIs (`/me`, staff, grants, roles, deactivation), append-only audit log, document numbering, dormant outbox/inbox, CORS for `pms-web`, architecture & ownership tests (no `com.sms` dependency).

BOM (Phase 3a, V10): `/api/v1/boms` — one global BOM per manufactured item, versions DRAFT → IN_REVIEW → APPROVED → SUPERSEDED/RETIRED, four-eyes approval (`BOM_MANAGE` / `BOM_APPROVE`, organization-wide), immutability after approval, cycle check and version diff.

Routing (Phase 3b, V11): `/api/v1/routings` — same version/approval model as BOMs, operations with workstation type, times, optional `idealCycleSeconds` (V15), and per-factory workstation assignment on the approved version (`ROUTING_ASSIGN`, factory scope).

Work orders & execution (Phase 3c-1..3c-3, V12–V14): `/api/v1/work-orders` — create, release (BOM/routing snapshot + FEFO material reservations), hold/resume/cancel, start/complete, issue/return/consume/scrap/output/defects with `Idempotency-Key`, expiry & quarantine posting guards (+ `INV_EXPIRED_OVERRIDE`), output `serial_policy` assignment & production lots, genealogy & serial/lot/pallet `/trace`, paginated `/api/v1/reservations`.

Shifts, downtime & Station mode (Phase 3e-1..3e-2, V15): `/api/v1/workstations`, `/api/v1/shifts`, `/api/v1/shift-calendar`, `/api/v1/workstation-shifts`, `/api/v1/downtime-categories`, `/api/v1/downtime-events` (`start`/`stop` with `Idempotency-Key`), and `/api/v1/workstations/{workstationId}/station`.

Scheduled jobs & notifications (Phase 3e-3..3e-4, V16–V17): Postgres-advisory-locked `ExpiryJobService` & `ReorderJobService` (logging to `platform.job_run_log`, enabled when `pms.jobs.enabled=true`), `/api/v1/replenishment-signals`, and factory-scoped in-app notifications at `/api/v1/notifications` (`LOW_STOCK`, `LOT_EXPIRING`, `LOT_EXPIRED`, `WO_ON_HOLD`, `APPROVAL_WAITING`; zero writes to dormant `integ.outbox_event`). Verified: 444 tests passing (`./mvnw test`).

Not yet: internal transfers & stock counts (2c-3), backflush, QC/costing (Phase 4), external notification channels, any integration with SMS (the dispatcher stays off).

## Run locally

```powershell
cd PMS
docker compose up -d          # pms-postgres on localhost:5433
cd pms-backend
./mvnw spring-boot:run        # port 8081
```

Configuration (environment variables, see `../.env.example`): `PMS_DB_URL`, `PMS_DB_USER`, `PMS_DB_PASSWORD`, `PMS_JWT_ISSUER`, `PMS_JWKS_URI`, `PMS_JWT_AUDIENCE`, and optionally `PMS_BOOTSTRAP_ADMIN_ISSUER` / `PMS_BOOTSTRAP_ADMIN_SUBJECT` to create the first super admin (ORG scope) at startup.

Tokens: a Supabase JWT carrying `app_metadata.principal_type = "staff"`. A valid token without an ACTIVE local staff profile is rejected (401). Roles, permissions and scopes are read from the PMS database on every request.

## Test

```powershell
cd PMS/pms-backend
./mvnw test
```

DB-backed tests use Testcontainers and need Docker running. The surefire config sets `api.version=1.44` because Testcontainers 1.20.x otherwise cannot talk to Docker Engine 29+.

## Item master (Phase 2a)

`/api/v1/uoms`, `/uom-conversions`, `/item-categories`, `/items` (+ `/factories/{id}/items`, `/items/{id}/factories`). Items are global; activation per factory is scoped. Permissions `ITEM_VIEW` / `ITEM_MANAGE`; master writes need ORG scope. See `docs/architecture/04-pms-database-design.md` §4.

## Inventory core (Phase 2b)

`/api/v1/stock`, `/stock/ledger`, `/stock/reconcile`, `/lots`, `/serials`, `/adjustments` (+ `/{id}/submit|approve|reject|cancel`), `/warehouses/{id}/bins`. Permissions `INV_VIEW`, `INV_ADJUST`, `INV_ADJUST_APPROVE` are evaluated per warehouse scope. Other modules change stock only through `InventoryPostingService.post(...)` inside their own transaction. When you add an inventory endpoint, add it to `InventoryIsolationIT` (ADR-017).

## Document numbers

`NumberingService.next(scopeId, scopeCode, docType, zone)` returns `{DOC}/{SCOPE_CODE}/{MM}/{YYYY}/{NNNN}`, e.g. `WO/F1/06/2026/0001`. The month and year are taken in the given time zone (the factory's `timezone`, not UTC). The month is part of the number; the running count is kept per (scope, doc type, year) and restarts each January (same as SMS). It runs inside the caller's transaction, so a rollback gives the number back.

## Integration plumbing (dormant)

`OutboxService.publish` stores events atomically with the business change; `InboxService.processOnce` makes consumers idempotent. `OutboxDispatcher` only exists when `pms.integration.enabled=true` and an `OutboxSender` bean is provided (none ships in Phase 1). Failed deliveries retry after 30 s, 2 min, 10 min, 1 h; the fifth failure marks the event `DEAD`.

## Safety rules

- Nobody can revoke the last effective organization-wide `SCOPE_GRANT` holder's grant or deactivate that profile (422), so the system cannot lock itself out.
- `/me` returns `permissions` and `orgWidePermissions`; admin actions need the permission with ORG scope, and the web UI hides them otherwise.

## Conventions

- Scoped data returns **404** when out of scope; a user with no effective grant for the endpoint's permission gets 403.
- Staff, grant, legal-entity and factory administration requires the permission with **ORG** scope.
- Every important change writes to `audit.audit_log` in the same transaction.
