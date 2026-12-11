# PMS Phase 1 / Slice 1 — Backend Foundation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A standalone, runnable `pms-backend` that authenticates staff via identity-only JWTs, resolves local staff profiles, and enforces organization/legal-entity/factory/warehouse scope on a first org API — proven by scope-isolation tests.

**Architecture:** New Spring Boot modular monolith in `PMS/pms-backend` (package `com.pms`), own PostgreSQL database and Flyway history, no dependency on SMS code/DB. Modules in this slice: `platform` (errors, audit, identity, scope), `org`, `iam`. Scope is enforced in the data layer, not only controllers.

**Tech Stack:** Java 21, Spring Boot 4.1.1 (same parent as `SMS/core-backend`), Spring Data JPA, Flyway, Spring Security OAuth2 resource server, springdoc, Lombok, JUnit 5, Testcontainers PostgreSQL 1.20.4, ArchUnit.

**Spec:** `docs/architecture/02-architecture.md` (§3.2, §6, §8, §9, ADR-002/011/012/015), `docs/architecture/04-pms-database-design.md` (§2, §3, §11 `audit`), `docs/architecture/01-assessment.md`.

## Global Constraints

- Package root `com.pms`; Java 21; Spring Boot parent `4.1.1`; Testcontainers `1.20.4` (match SMS).
- PMS has **its own** database/credentials; default JDBC URL `jdbc:postgresql://localhost:5433/pms` (SMS uses 5432). Flyway locations `classpath:db/migration`; versions `V1__…` contiguous.
- **No class in `com.pms` may reference `com.sms`; no migration may mention SMS objects** (enforced by tests in Task 7).
- JWT carries identity only. Authorities come from the local DB per request; no roles/permissions/scope read from the token.
- Required token checks: valid signature (JWKS), issuer in configured list, `app_metadata.principal_type == "staff"`, local `iam.staff_profile` exists and is `ACTIVE`. Otherwise 401.
- Profile key is `(identity_issuer, auth_subject)` UNIQUE (ADR-012).
- Scope types: `ORG`, `LEGAL_ENTITY`, `FACTORY`, `WAREHOUSE`. Every factory belongs to exactly one legal entity (NOT NULL FK).
- Out-of-scope reads return **404**, not 403 (no existence leak).
- API prefix `/api/v1`; error body shape `ApiError(timestamp, status, error, message, path)` as in SMS.
- Audit log is append-only (`REVOKE UPDATE, DELETE` on `audit.audit_log` for the app role is not possible in tests; enforce with a DB trigger that raises on UPDATE/DELETE).
- Out of scope for this slice: items, inventory, BOM, work orders, outbox/inbox, numbering, `pms-web`, `pms-mobile`, Redis, integration with SMS.
- Tests that need PostgreSQL use Testcontainers (Docker required); pure unit tests must not.

## Review Focus

1. **Expired or revoked scope grant** must stop granting access immediately (grant with `valid_to` in the past, grant with `revoked_at` set) — tested in Task 5 and Task 6.
2. **Valid customer token / unknown issuer / profile `INACTIVE`** must get 401, never reach controllers — Task 4.
3. **Warehouse in another factory addressed by id** (`GET /warehouses/{id}` out of scope) must return 404, and list endpoints must not include it — Task 6.
4. **WAREHOUSE-scoped grant** must not let the user see sibling warehouses or the factory's other data — Task 5/6.
5. **Duplicate `(issuer, subject)` profile creation and creating a grant for a non-existent scope id** must fail with 409/404 and leave no partial rows — Task 6.

---

### Task 1: Project scaffold and compose

**Files:**
- Create: `PMS/pms-backend/pom.xml`, `PMS/pms-backend/mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties` (copy from `SMS/core-backend`), `PMS/pms-backend/.gitignore`, `Dockerfile` (same pattern as SMS, user `pmsuser`)
- Create: `PMS/pms-backend/src/main/java/com/pms/PmsApplication.java`
- Create: `PMS/pms-backend/src/main/resources/application.yml`
- Create: `PMS/docker-compose.yml` (service `pms-postgres`, image `postgres:16-alpine`, port `${PMS_POSTGRES_PORT:-5433}`, db `pms`, volume `pms-postgres-data`), `PMS/.env.example`
- Test: `PMS/pms-backend/src/test/java/com/pms/support/PostgresIT.java`, `.../PmsApplicationIT.java`

**Interfaces:**
- Produces: `abstract class PostgresIT` — Spring Boot test base (`@SpringBootTest`, `@Testcontainers`, static `PostgreSQLContainer<?>` `postgres:16-alpine` wired via `@DynamicPropertySource` to `spring.datasource.*`, plus a test JWKS-free security setup left to later tasks). All DB-backed tests extend it.
- Produces: `application.yml` keys `pms.identity.issuers[]`, `pms.identity.allowed-principal-types`, `pms.bootstrap.admin-issuer`, `pms.bootstrap.admin-subject` (empty by default).

- [ ] **Step 1: Write failing test** `PmsApplicationIT.contextLoads()` extending `PostgresIT`; asserts the `ApplicationContext` starts and `GET /actuator/health` returns 200 with status `UP`.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=PmsApplicationIT test` in `PMS/pms-backend`. Expected: FAIL (no pom/app).
- [ ] **Step 3: Create the scaffold.** Dependencies = SMS's minus Redis, mail, POI; plus `archunit-junit5` (test). `spring.jpa.hibernate.ddl-auto=validate`, `open-in-view=false`, JPA auditing enabled in a `JpaAuditingConfig`. Actuator exposes `health,info`. Temporary security config permits `/actuator/health` and requires auth elsewhere (replaced in Task 4).
- [ ] **Step 4: Run** the same command. Expected: PASS. Also `docker compose -f PMS/docker-compose.yml config -q` exits 0.
- [ ] **Step 5: Commit** `feat(pms): scaffold pms-backend with own postgres compose`.

### Task 2: Platform commons (base entity, errors)

**Files:**
- Create: `com/pms/platform/audit/BaseEntity.java`, `com/pms/platform/audit/AuditorAwareImpl.java`
- Create: `com/pms/platform/web/{ApiError,BusinessRuleException,ConflictException,NotFoundException,GlobalExceptionHandler}.java`
- Test: `com/pms/platform/web/GlobalExceptionHandlerTest.java`

**Interfaces:**
- Produces: `BaseEntity` (`UUID id`, `Instant createdAt/updatedAt`, `UUID createdBy/updatedBy`, `Long version` with `@Version`); `AuditorAwareImpl implements AuditorAware<UUID>` reading `PmsPrincipal.staffProfileId()` (type arrives in Task 4; until then returns empty — declare the dependency as `SecurityContextHolder` authentication `getPrincipal() instanceof AuditablePrincipal` where `interface AuditablePrincipal { UUID auditId(); }` defined here).
- Produces: `NotFoundException(String)`→404, `ConflictException(String)`→409, `BusinessRuleException(String)`→422; handler also maps `MethodArgumentNotValidException`→400, `AccessDeniedException`→403, unhandled→500 with generic message.

- [ ] **Step 1: Write failing tests** in a standalone MockMvc setup (no DB): a throwaway controller throws each exception; assert status code and that `ApiError.path` equals the request URI and 500 never leaks the exception message.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=GlobalExceptionHandlerTest test`. Expected FAIL.
- [ ] **Step 3: Implement** the classes above, mirroring `SMS/core-backend/.../common/web` behavior (copy the pattern, not the code reference).
- [ ] **Step 4: Run** the test. Expected PASS.
- [ ] **Step 5: Commit** `feat(pms): add base entity and error contract`.

### Task 3: Schema V1 — org, iam, audit (+ seeds)

**Files:**
- Create: `src/main/resources/db/migration/V1__org_iam_audit.sql`, `V2__seed_permissions_roles.sql`
- Test: `com/pms/infrastructure/MigrationIT.java` (extends `PostgresIT`), `com/pms/infrastructure/MigrationFilesTest.java` (no DB)

**Interfaces:**
- Produces tables exactly as `docs/architecture/04-pms-database-design.md` §3: schemas `org`, `iam`, `audit`; `org.organization`, `org.legal_entity`, `org.factory (legal_entity_id NOT NULL)`, `org.warehouse`, `org.bin`, `org.workstation`; `iam.permission`, `iam.role`, `iam.role_permission`, `iam.staff_profile (UNIQUE(identity_issuer, auth_subject), status ACTIVE|INACTIVE)`, `iam.staff_scope_grant (scope_type CHECK in ORG|LEGAL_ENTITY|FACTORY|WAREHOUSE; CHECK (scope_type='ORG') = (scope_id IS NULL))`; `audit.audit_log` with trigger `audit.forbid_mutation()` raising on UPDATE/DELETE. All tables carry `id uuid` default `gen_random_uuid()`, audit columns, `version bigint` where mutable.
- Produces seed permissions (codes): `ORG_VIEW, ORG_MANAGE, STAFF_VIEW, STAFF_MANAGE, SCOPE_GRANT, AUDIT_VIEW` and roles `SUPER_ADMIN` (all), `FACTORY_MANAGER` (`ORG_VIEW`), `VIEWER` (`ORG_VIEW`).

- [ ] **Step 1: Write failing tests.** `MigrationFilesTest`: versions contiguous from 1; no file text matches `(?i)\bsms\b|core-backend|dblink|postgres_fdw`; no `DROP TABLE`. `MigrationIT`: after startup, inserting a factory without legal entity fails; two staff profiles with same `(issuer, subject)` fail; a grant with `scope_type='ORG'` and non-null `scope_id` fails; `UPDATE` and `DELETE` on `audit.audit_log` each raise.
- [ ] **Step 2: Run** `./mvnw -q -Dtest='Migration*' test`. Expected FAIL.
- [ ] **Step 3: Write the SQL** per the interface block.
- [ ] **Step 4: Run** the tests. Expected PASS.
- [ ] **Step 5: Commit** `feat(pms): add org, iam and audit schema`.

### Task 4: Identity — multi-issuer JWT, principal-type check, local profile

**Files:**
- Create: `com/pms/platform/identity/{AuthenticatedIdentity,IdentityProperties,IdentityJwtConverter,PmsPrincipal,PmsAuthenticationToken}.java`, `com/pms/platform/identity/SecurityConfig.java`
- Create: `com/pms/iam/{StaffProfile,StaffProfileRepository,StaffStatus}.java`
- Test: `com/pms/platform/identity/IdentityJwtConverterTest.java` (unit), `com/pms/platform/identity/IdentitySecurityIT.java` (MockMvc + `SecurityMockMvcRequestPostProcessors.jwt()`)

**Interfaces:**
- Produces: `record AuthenticatedIdentity(String issuer, String subject, String principalType, String email)`; `IdentityProperties` binding `pms.identity.issuers` as `List<Issuer(String issuer, String jwksUri, String audience)>` and `allowedPrincipalTypes` (default `[staff]`); `record PmsPrincipal(UUID staffProfileId, String issuer, String subject, Set<String> permissions, ScopeContext scope) implements AuditablePrincipal` (`ScopeContext` from Task 5 — in this task construct with `ScopeContext.empty()` and authorities from role permissions); `IdentityJwtConverter implements Converter<Jwt, AbstractAuthenticationToken>` that throws `BadCredentialsException` (→401) when `app_metadata.principal_type` is missing/not allowed, issuer not configured, or no `ACTIVE` `StaffProfile` for `(iss, sub)`.
- Consumes: `StaffProfileRepository.findByIdentityIssuerAndAuthSubject(String, String): Optional<StaffProfile>`.
- Security chain: `/actuator/health` open, everything else authenticated, multi-issuer via `JwtIssuerAuthenticationManagerResolver`.

- [ ] **Step 1: Write failing tests.** Unit: converter rejects `principal_type=customer`, missing claim, unknown issuer, inactive profile, and profile of a *different issuer with the same subject*; accepts an active staff profile and maps `iam` role permissions to authorities. MockMvc IT: customer-type JWT → 401 on `GET /api/v1/organization`; staff JWT without profile → 401; no token → 401.
- [ ] **Step 2: Run** `./mvnw -q -Dtest='Identity*' test`. Expected FAIL.
- [ ] **Step 3: Implement** the types above. The converter reads claims only for identity; permissions come from `iam.role_permission` through the profile's non-revoked grants (permission set is the union; scope handled in Task 5).
- [ ] **Step 4: Run** the tests. Expected PASS.
- [ ] **Step 5: Commit** `feat(pms): identity-only JWT with local staff profile resolution`.

### Task 5: Scope model and guard

**Files:**
- Create: `com/pms/platform/scope/{ScopeContext,ScopeGrantView,ScopeService,ScopeGuard,ScopedSpec}.java`
- Modify: `IdentityJwtConverter` to build `ScopeContext` through `ScopeService.contextFor(UUID staffProfileId)`
- Test: `com/pms/platform/scope/ScopeContextTest.java` (unit, no DB), `ScopeServiceIT.java`

**Interfaces:**
- Produces: `record ScopeGrantView(String permissionCode, String scopeType, UUID scopeId)`; `final class ScopeContext` with `static ScopeContext of(Collection<ScopeGrantView> grants, ScopeCatalog catalog)`, `static ScopeContext empty()`, `boolean can(String permission, UUID factoryId)`, `boolean canWarehouse(String permission, UUID factoryId, UUID warehouseId)`, `Set<UUID> factoryIds(String permission)` (resolved), `Set<UUID> warehouseIds(String permission)`; `interface ScopeCatalog { Set<UUID> factoriesOfLegalEntity(UUID); Set<UUID> allFactories(); Optional<UUID> factoryOfWarehouse(UUID); }`.
- Produces: `ScopeService.contextFor(UUID staffProfileId): ScopeContext` — loads only grants with `revoked_at IS NULL AND (valid_from IS NULL OR valid_from<=now) AND (valid_to IS NULL OR valid_to>now)`; `@Component("scope") ScopeGuard` with `boolean can(String permission, UUID factoryId)` for `@PreAuthorize("@scope.can('ORG_VIEW', #factoryId)")`; `ScopedSpec.factoryIn<T>(String factoryAttr, Set<UUID> ids): Specification<T>` (empty set → matches nothing).
- Semantics: `ORG` ⇒ all factories; `LEGAL_ENTITY` ⇒ factories of that entity; `FACTORY` ⇒ that factory (and its warehouses); `WAREHOUSE` ⇒ only that warehouse (factory-level `can` false, `canWarehouse` true only for that warehouse).

- [ ] **Step 1: Write failing tests.** Unit: ORG grant → all factories; LEGAL_ENTITY → exactly that entity's factories; FACTORY A grant → `can(A)` true, `can(B)` false; WAREHOUSE W1 grant → `canWarehouse(F,W1)` true, `canWarehouse(F,W2)` false and `can(F)` false; permission mismatch → false; empty context → everything false. IT: expired grant and revoked grant are not loaded (Review Focus 1, 4).
- [ ] **Step 2: Run** `./mvnw -q -Dtest='Scope*' test`. Expected FAIL.
- [ ] **Step 3: Implement** the types; `ScopeCatalog` implemented by `ScopeService` from `org.*` repositories.
- [ ] **Step 4: Run** the tests. Expected PASS.
- [ ] **Step 5: Commit** `feat(pms): scope context, guard and scoped specifications`.

### Task 6: Org + IAM admin APIs with isolation tests

**Files:**
- Create: `com/pms/org/{LegalEntity,Factory,Warehouse}.java` + repositories + DTOs + `OrgController`/`OrgService`; `com/pms/iam/{StaffController,StaffService,GrantRequest,StaffRequest}.java`; `com/pms/platform/audit/{AuditLog,AuditLogRepository,AuditService}.java`; `com/pms/platform/bootstrap/AdminBootstrap.java`
- Test: `com/pms/org/OrgScopeIsolationIT.java`, `com/pms/iam/StaffAdminIT.java`

**Interfaces:**
- Endpoints (all under `/api/v1`): `POST/GET /legal-entities`, `POST/GET /factories`, `GET /factories/{id}`, `POST/GET /factories/{id}/warehouses`, `GET /warehouses/{id}`; `POST /staff` (`StaffRequest(issuer, subject, fullName, email, employeeNo)`), `POST /staff/{id}/grants` (`GrantRequest(roleCode, scopeType, scopeId, validFrom, validTo, reason)`), `DELETE /staff/{id}/grants/{grantId}` (sets `revoked_at`).
- Permissions: reads `ORG_VIEW`, writes `ORG_MANAGE`, staff `STAFF_MANAGE`, grants `SCOPE_GRANT`. List endpoints filter with `ScopedSpec` by `ScopeContext.factoryIds(permission)`; id endpoints check scope and return 404 when out of scope.
- Produces: `AuditService.record(String action, String entityType, UUID entityId, UUID factoryId, Object before, Object after)`; called for staff create, grant create/revoke, factory/warehouse create.
- `AdminBootstrap`: if `pms.bootstrap.admin-subject` is set and no profile exists for it, create profile + `SUPER_ADMIN` `ORG` grant (idempotent).

- [ ] **Step 1: Write failing ITs.** Fixture: legal entity L, factories A and B, warehouses A1, A2 (in A), B1; users: `adminOrg` (ORG), `mgrA` (FACTORY A), `whA1` (WAREHOUSE A1), `mgrB`. Assert: `mgrA` lists only A (+ its warehouses); `mgrA GET /warehouses/B1` → 404 and `GET /factories/B` → 404; `whA1` sees only A1 and gets 404 for A2; `adminOrg` sees all; revoked or expired grants → empty lists/404; creating a duplicate `(issuer, subject)` → 409 and exactly one row; grant for non-existent factory id → 404 and no grant row; a user without `STAFF_MANAGE` → 403; every grant change writes an `audit.audit_log` row.
- [ ] **Step 2: Run** `./mvnw -q -Dtest='OrgScopeIsolationIT,StaffAdminIT' test`. Expected FAIL.
- [ ] **Step 3: Implement** entities (extend `BaseEntity`, tables from Task 3), services (transactional; validation errors raised before any insert), controllers with `@PreAuthorize` using `@scope.can` for create-in-factory endpoints and scope-filtered queries for lists.
- [ ] **Step 4: Run** the tests. Expected PASS.
- [ ] **Step 5: Commit** `feat(pms): org and staff admin APIs with backend scope enforcement`.

### Task 7: Standalone guard rails and docs

**Files:**
- Create: `com/pms/architecture/StandaloneArchitectureTest.java`, `PMS/pms-backend/README.md`
- Modify: `PMS/README.md` (status: Phase 1 slice 1 done), `docs/architecture/05-roadmap-and-base-code-plan.md` (mark slice 1 progress)

**Interfaces:**
- Produces ArchUnit rules: no class in `com.pms..` depends on `com.sms..`; `com.pms.org` and `com.pms.iam` do not access each other's repositories (only through services); entities in `com.pms.org` and `com.pms.iam` are not accessed by `controller` classes of other modules.

- [ ] **Step 1: Write failing/guard tests** as above.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=StandaloneArchitectureTest test`. If a rule is violated, fix the code, not the rule.
- [ ] **Step 3: Write README** (how to run: `docker compose -f ../docker-compose.yml up -d`, env vars, `./mvnw test`).
- [ ] **Step 4: Run the full suite** `./mvnw -q test`. Expected: all PASS; confirm `git diff --stat -- SMS` is empty.
- [ ] **Step 5: Commit** `test(pms): enforce standalone architecture rules; document backend`.

---

## Self-review notes

- **Spec coverage:** identity-only JWT + `principal_type` + local profile + multi-issuer (Tasks 4), scope types incl. `LEGAL_ENTITY` and data-layer enforcement with 404 (5–6), legal entity ↔ factory NOT NULL (3), audit append-only (3, 6), standalone enforcement (7). Deferred by design: numbering, outbox/inbox, items, `pms-web`/`pms-mobile`, RLS decision (Phase 2) — next slice plans.
- **Type consistency:** `ScopeContext`, `PmsPrincipal`, `AuditablePrincipal`, `ScopeCatalog` names are used identically across Tasks 2, 4, 5, 6.
- **Risk:** Task 4 introduces `ScopeContext.empty()` before Task 5 defines it; the implementer should create the type skeleton in Task 4 (signatures above) and fill it in Task 5.
