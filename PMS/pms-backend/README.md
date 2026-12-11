# pms-backend

Standalone Production Management System backend (Spring Boot 4.1, Java 21, PostgreSQL 16). Own database, no dependency on SMS. Architecture: `../../docs/architecture/`.

## Status — Phase 1, slice 1 (foundation)

Done: project scaffold, error contract, schema `org`/`iam`/`audit` (+ seeded permissions and roles), identity-only JWT with multi-issuer config and a mandatory local staff profile, scope model (`ORG` / `LEGAL_ENTITY` / `FACTORY` / `WAREHOUSE`) enforced in queries, org and staff-admin APIs, append-only audit log, architecture tests (no `com.sms` dependency).

Not yet: items, inventory, BOM, work orders, numbering, outbox/inbox, `pms-web`, `pms-mobile`, integration with SMS.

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

## Conventions

- Scoped data returns **404** when out of scope; a user with no effective grant for the endpoint's permission gets 403.
- Staff, grant, legal-entity and factory administration requires the permission with **ORG** scope.
- Every important change writes to `audit.audit_log` in the same transaction.
