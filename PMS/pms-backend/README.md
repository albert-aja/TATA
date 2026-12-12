# pms-backend

Standalone Production Management System backend (Spring Boot 4.1, Java 21, PostgreSQL 16). Own database, no dependency on SMS. Architecture: `../../docs/architecture/`.

## Status — Phase 1 complete

Done: project scaffold, error contract, schemas `org`/`iam`/`audit`/`platform`/`integ`, identity-only JWT with multi-issuer config and a mandatory local staff profile, scope model (`ORG` / `LEGAL_ENTITY` / `FACTORY` / `WAREHOUSE`) enforced in queries, org and staff-admin APIs (`/me`, staff, grants, roles, deactivation), append-only audit log, document numbering, dormant outbox/inbox with a retrying dispatcher, CORS for `pms-web`, architecture tests (no `com.sms` dependency).

BOM (Phase 3a): `/api/v1/boms` — one global BOM per manufactured item, versions DRAFT → IN_REVIEW → APPROVED → SUPERSEDED/RETIRED, four-eyes approval (`BOM_MANAGE` / `BOM_APPROVE`, organization-wide), immutability after approval, cycle check and version diff.

Routing (Phase 3b): `/api/v1/routings` — same version/approval model as BOMs, operations with a workstation type and times, plus per-factory workstation assignment on the approved version (`ROUTING_ASSIGN`, factory scope).

Work orders (Phase 3c-1): `/api/v1/work-orders` — create, release (freezes the approved BOM and routing versions into material requirements and operations), hold/resume/cancel, status history; per-factory `WO_VIEW`/`WO_MANAGE`/`WO_RELEASE`. Execution (3c-2): issue, return, consumption, scrap, output and complete under `WO_EXECUTE`, with Idempotency-Key, an append-only movement log, genealogy and lot trace; WIP is derived from the movements and stock moves only at issue, return and output.

Not yet: reservations, backflush, `pms-mobile`, any integration with SMS (the dispatcher has no transport and stays off).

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
