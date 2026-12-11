# PMS Phase 1 Completion Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Finish roadmap Phase 1: document numbering, dormant outbox/inbox, the read/admin APIs the UI needs, and a working `pms-web` shell with login, home and admin pages.

**Architecture:** Backend stays the `com.pms` modular monolith from slice 1 (own DB, no SMS dependency). New `platform.numbering` and `platform.integration` (outbox/inbox, disabled by default). `pms-web` is a React 19 + MUI SPA forked in structure (not code-linked) from `SMS/sms-web`; it talks only to `pms-backend`.

**Tech Stack:** Backend: Java 21, Spring Boot 4.1.1, Flyway, Testcontainers 1.20.4 (surefire `api.version=1.44`), ArchUnit. Frontend: React 19, TypeScript ~6, Vite 8, MUI 9, TanStack Query 5, react-router 7, zustand 5, axios, @supabase/supabase-js 2, react-hook-form + zod, notistack, Vitest 4 + Testing Library.

**Spec:** `docs/architecture/02-architecture.md` (§3.2, §6, §9, §10, ADR-007, ADR-010, ADR-011), `03-integration-contracts.md` §6–7, `04-pms-database-design.md` §11, `05-roadmap-and-base-code-plan.md` Phase 1. Predecessor plan: `2026-12-11-pms-phase1-slice1-foundation.md` (done, merged).

## Global Constraints

- Backend rules from the predecessor plan still apply: no `com.sms` dependency, no SMS objects in migrations, tests in `*Test`/`*IT`, out-of-scope data → 404, admin actions need the permission with ORG scope, audit rows written in the same transaction.
- Flyway versions continue contiguously: next is `V3`.
- Document number format: `{DOC}/{SCOPE_CODE}/{MM}/{YYYY}/{NNNN}` (e.g. `WO/F1/06/2026/0001`, same layout as SMS), counter per `(scope_id, doc_type, year)` — the month appears in the number but the running count continues through the year and restarts each January (as SMS does); **Postgres only** (ADR-007; no Redis).
- Outbox/inbox exist but are **dormant**: `pms.integration.enabled` defaults to `false`; nothing is sent and no SMS client exists.
- Backoff schedule for failed deliveries: 30 s, 2 min, 10 min, 1 h, 6 h; **max 5 attempts**, then status `DEAD`.
- Backend default port 8081; `pms-web` dev port **5174**; CORS allowed origin property `pms.web.allowed-origin` default `http://localhost:5174`; never `*`.
- `pms-web` env vars: `VITE_API_BASE_URL` (default `http://localhost:8081`), `VITE_SUPABASE_URL`, `VITE_SUPABASE_ANON_KEY`. No secrets committed; `.env.example` only.
- Frontend permission checks only hide UI; the backend remains the authority. UI copy in English (i18n framework deferred).
- No `pms-mobile`, no items/inventory/BOM screens in this plan.

## Review Focus

1. **Concurrent numbering:** parallel callers on the same scope must never receive a duplicate, and a rolled-back transaction must not consume a number — Task 1.
2. **Outbox atomicity:** an event published inside a failing transaction must not exist afterwards — Task 2.
3. **Dormant means dormant:** with integration disabled, or the partner disabled, nothing is sent; a failing sender is retried with backoff and ends `DEAD` after 5 attempts, never silently dropped — Task 2.
4. **Inbox idempotency:** a replayed `event_id` runs the handler once; a handler exception leaves no inbox row so a retry can succeed — Task 2.
5. **UI vs backend authority:** a user lacking a permission sees no menu entry and is redirected from the route; a 401 from the API sends the user to login; a cross-origin preflight from a non-allowed origin gets no CORS grant — Tasks 4, 6.
6. **Self-lockout:** deactivating your own staff profile is rejected, and a deactivated profile's token gets 401 — Task 3.

---

### Task 1: Document numbering

**Files:**
- Create: `PMS/pms-backend/src/main/resources/db/migration/V3__document_counter.sql`
- Create: `.../com/pms/platform/numbering/NumberingService.java`, `.../platform/config/ClockConfig.java`
- Test: `.../com/pms/platform/numbering/NumberingServiceIT.java`

**Interfaces:**
- Produces: table `platform.document_counter(scope_id uuid, doc_type varchar(20), year int, last_value bigint, PRIMARY KEY(scope_id, doc_type, year))` (schema `platform` created in this migration).
- Produces: `@Service NumberingService` with `String next(UUID scopeId, String scopeCode, String docType)` (public, `@Transactional(propagation = MANDATORY)` — the counter increment must join the caller's transaction) and a `java.time.Clock` bean (`ClockConfig`, UTC system clock) used for the year.

- [ ] **Step 1: Write failing tests** (`NumberingServiceIT`, extends `PostgresIT`, inject a fixed `Clock` via `@TestConfiguration` `@Primary` set to 2026-06-01T00:00:00Z): first call (clock 2026-06-01) returns `WO/F1/06/2026/0001`, second `…/0002`; a call after the clock moves to 2026-07-15 returns `WO/F1/07/2026/0003` (month changes, count continues); different `docType` and different `scopeId` have independent sequences; year rollover (clock moved to 2027-01-02) returns `WO/F1/01/2027/0001`; calling outside a transaction throws `IllegalTransactionStateException`; **rollback test:** inside a `TransactionTemplate` that throws after `next`, the following call returns the same number again (no leak); **concurrency test:** 16 threads × 25 calls each in their own transactions on one scope yield 400 distinct numbers `0001…0400`.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=NumberingServiceIT test` in `PMS/pms-backend`. Expected: FAIL (compilation).
- [ ] **Step 3: Implement.** Single atomic statement `insert … values (?,?,?,1) on conflict (scope_id, doc_type, year) do update set last_value = platform.document_counter.last_value + 1 returning last_value` via `JdbcTemplate`; format with `String.format("%s/%s/%02d/%d/%04d", docType, scopeCode, month, year, n)` using month and year from the `Clock`.
- [ ] **Step 4: Run** the test. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add transactional document numbering`.

### Task 2: Outbox, inbox and dormant dispatcher

**Files:**
- Create: `V4__integration_outbox_inbox.sql` (schema `integ`)
- Create: `.../com/pms/platform/integration/{OutboxService,OutboxMessage,InboxService,OutboxSender,SendResult,OutboxDispatcher,IntegrationProperties}.java`
- Test: `.../platform/integration/{OutboxServiceIT,InboxServiceIT,OutboxDispatcherIT}.java`

**Interfaces:**
- Produces tables per `docs/architecture/04-pms-database-design.md` §11 `integ`: `integration_partner(id, code UNIQUE, type, base_url, enabled default false, auth_mode, secret_ref, supported_versions, audit cols)`, `outbox_event(id, event_id UNIQUE, event_type, event_version int, aggregate_type, aggregate_id, aggregate_version bigint, correlation_id, partner_id NULL → partner, payload jsonb, status CHECK in (PENDING,SENT,FAILED,DEAD) default PENDING, attempts int default 0, next_attempt_at timestamptz, last_error, created_at, sent_at)`, `inbox_event(event_id uuid PK, partner_id, event_type, received_at, status CHECK in (PROCESSED), processed_at, result jsonb)`, `delivery_log(id, outbox_id, attempt_no, at, http_status, latency_ms, error, payload_sha256)`.
- Produces: `record OutboxMessage(UUID eventId, String eventType, int eventVersion, String aggregateType, UUID aggregateId, long aggregateVersion, UUID correlationId, UUID partnerId, String payloadJson)`.
- Produces: `OutboxService.publish(OutboxMessage m): void` (`@Transactional(propagation = MANDATORY)`; inserts `PENDING`, `next_attempt_at = now()`).
- Produces: `InboxService.processOnce(UUID eventId, UUID partnerId, String eventType, Runnable handler): boolean` (`@Transactional`; inserts `inbox_event` first, returns `false` without running the handler when the id already exists, otherwise runs the handler and returns `true`; a handler exception rolls the inbox row back).
- Produces: `interface OutboxSender { SendResult send(OutboxMessage message, String partnerCode); }`, `record SendResult(boolean success, Integer httpStatus, String error, long latencyMs)`. **No implementation ships in this plan.**
- Produces: `OutboxDispatcher` (`@ConditionalOnProperty("pms.integration.enabled" = true)`, requires an `OutboxSender` bean) with `int dispatchOnce()` (also driven by `@Scheduled(fixedDelayString = "${pms.integration.poll-ms:5000}")`); selects due rows with `FOR UPDATE SKIP LOCKED` whose partner exists and `enabled`, calls the sender, writes `delivery_log`, sets `SENT`+`sent_at` on success, otherwise `FAILED`, `attempts+1`, `next_attempt_at = now + backoff[attempts]`, and `DEAD` once `attempts` reaches 5. `IntegrationProperties(boolean enabled, long pollMs)` bound to `pms.integration`.

- [ ] **Step 1: Write failing tests.** `OutboxServiceIT`: publish inside a committed transaction → row exists `PENDING`; publish inside a transaction that then throws → **no row**; publish outside a transaction → exception; duplicate `eventId` → `DataIntegrityViolationException`. `InboxServiceIT`: first `processOnce` runs handler once and returns `true`; replay returns `false` and the handler counter stays 1; handler that throws → exception propagates and `inbox_event` has **no** row, a retry with a working handler then succeeds. `OutboxDispatcherIT` (construct the dispatcher with a fake `OutboxSender` and a mutable `Clock`; tests insert partner + events by SQL): success → `SENT`, `delivery_log` has 1 row; partner `enabled=false` → untouched `PENDING`, sender never called; event with `partner_id` NULL → untouched; failing sender → `FAILED`, `attempts=1`, `next_attempt_at` = now+30 s, not retried before that time and retried after; after 5 failures the status is `DEAD` and it is never selected again; a test asserting no `OutboxDispatcher` bean exists when `pms.integration.enabled` is unset (use `ApplicationContextRunner` or `@SpringBootTest` context check).
- [ ] **Step 2: Run** `./mvnw -q -Dtest='Outbox*,Inbox*' test`. Expected: FAIL.
- [ ] **Step 3: Implement** the migration and classes above; JSON payload stored via `?::jsonb`; backoff as a `Duration[]` constant; `@EnableScheduling` on a config class that is itself conditional on the same property.
- [ ] **Step 4: Run** the tests. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add dormant outbox/inbox with retrying dispatcher`.

### Task 3: Profile and admin read APIs (`/me`, staff list, roles, deactivate)

**Files:**
- Modify: `.../platform/scope/LocationDirectory.java` (add `Optional<String> name(String scopeType, UUID scopeId)`), `.../org/OrgScopeCatalog.java` (implement), `.../iam/StaffService.java`, `.../iam/StaffController.java`, `.../iam/IamDtos.java`, `.../iam/IamRepositories.java`
- Create: `.../iam/MeController.java`, `.../iam/RoleController.java`
- Test: `.../iam/MeAndStaffReadIT.java`

**Interfaces:**
- Produces endpoints (all `/api/v1`): `GET /me` → `MeResponse(UUID staffProfileId, String fullName, String email, Set<String> permissions, List<MeGrant> grants)` with `MeGrant(String roleCode, String scopeType, UUID scopeId, String scopeName)` — effective grants only; any authenticated staff. `GET /staff` → `List<StaffResponse>` (`STAFF_VIEW` ORG-wide, else 403). `GET /staff/{id}/grants` → `List<GrantResponse>` (extend `GrantResponse` with `String scopeName, Instant revokedAt`), includes revoked and expired, `STAFF_VIEW` ORG-wide. `GET /roles` → `List<RoleResponse(UUID id, String code, String name, List<String> permissions)>` (`STAFF_VIEW`). `POST /staff/{id}/deactivate` and `/activate` → `StaffResponse` (`STAFF_MANAGE` ORG-wide, audit `STAFF_DEACTIVATED`/`STAFF_ACTIVATED`).
- Rule: deactivating the caller's own profile → `BusinessRuleException` (422), no change.
- Produces: `StaffResponse` unchanged shape.

- [ ] **Step 1: Write failing tests** (`MeAndStaffReadIT`, same fixture style as `StaffAdminIT`): `/me` returns permissions and grants with names, excludes a revoked grant; `/staff` and `/roles` → 403 for a FACTORY-scoped admin and 200 for ORG-wide admin; `/staff/{id}/grants` shows a revoked grant with `revokedAt`; deactivate sets `INACTIVE`, writes audit, and **that profile's token then gets 401 on `/me`**; deactivating own profile → 422 and status unchanged; reactivate restores access; unknown id → 404.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=MeAndStaffReadIT test`. Expected: FAIL.
- [ ] **Step 3: Implement** endpoints; `MeController` builds `MeResponse` from the `PmsPrincipal` + a query of effective grants joined to roles (reuse the grant SQL; resolve names through `LocationDirectory.name`); `RoleController` reads `iam.role` + `iam.role_permission`.
- [ ] **Step 4: Run** the tests, then the full suite `./mvnw -q test`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add me, staff, grants and roles read APIs and staff deactivation`.

### Task 4: CORS for pms-web

**Files:**
- Modify: `.../platform/identity/SecurityConfig.java`, `src/main/resources/application.yml`
- Create: `.../platform/identity/CorsProperties.java` (optional; may use `@Value`)
- Test: `.../platform/identity/CorsIT.java`

**Interfaces:**
- Produces: property `pms.web.allowed-origin` (default `http://localhost:5174`, comma-separated list allowed); CORS enabled in the security chain with methods `GET, POST, PUT, DELETE, OPTIONS`, headers `Authorization, Content-Type`, `allowCredentials=false`, max age 3600.

- [ ] **Step 1: Write failing test** (`CorsIT`, MockMvc): `OPTIONS /api/v1/me` with `Origin: http://localhost:5174` and `Access-Control-Request-Method: GET` → 200 with `Access-Control-Allow-Origin: http://localhost:5174`; with `Origin: https://evil.example` → 403 (no allow-origin header); an actual `GET /api/v1/me` without token from the allowed origin still → 401.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=CorsIT test`. Expected: FAIL.
- [ ] **Step 3: Implement** `CorsConfigurationSource` bean and `http.cors(...)` in the chain.
- [ ] **Step 4: Run** the test. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): restrict CORS to configured web origin`.

### Task 5: pms-web scaffold, auth and session

**Files (all under `PMS/pms-web/`):**
- Create: `package.json`, `tsconfig*.json`, `vite.config.ts` (port 5174, Vitest jsdom config like `SMS/sms-web/vite.config.ts`), `eslint.config.js`, `index.html`, `.gitignore`, `.env.example`, `Dockerfile` + `nginx.conf` (same static-SPA pattern as `SMS/sms-web/Dockerfile`), `README.md`
- Create: `src/main.tsx`, `src/App.tsx`, `src/theme.ts`, `src/lib/{apiClient,supabaseClient,queryClient}.ts`, `src/store/authStore.ts`, `src/hooks/useSessionBootstrap.ts`, `src/components/ProtectedRoute.tsx`, `src/pages/LoginPage.tsx`, `src/test/setup.ts`
- Test: `src/store/authStore.test.ts`, `src/components/ProtectedRoute.test.tsx`, `src/lib/apiClient.test.ts`, `src/pages/LoginPage.test.tsx`

**Interfaces:**
- Produces: `useAuthStore` (zustand) with `profile: StaffProfile | null` (`{ id: string; fullName: string; email?: string; permissions: string[]; grants: Grant[] }`, `Grant = { roleCode; scopeType: "ORG"|"LEGAL_ENTITY"|"FACTORY"|"WAREHOUSE"; scopeId: string|null; scopeName: string|null }`), `loaded: boolean`, `setProfile`, `setLoaded`, `hasPermission(code): boolean`, `clear()`.
- Produces: `apiClient` (axios, `baseURL = import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8081"`, adds `Authorization: Bearer <supabase access token>`; **on HTTP 401 calls `supabase.auth.signOut()` and `useAuthStore.getState().clear()`**, other errors show a snackbar with the backend `message`).
- Produces: `useSessionBootstrap()` loading `GET /api/v1/me` into the store on every Supabase session change (no session or `/me` failure → `profile = null`, `loaded = true`).
- Produces: `<ProtectedRoute requiredPermission?>` redirecting to `/login` when no profile and to `/` when the permission is missing; `LoginPage` doing Supabase email/password sign-in and navigating to `/` (error message shown on failure).

- [ ] **Step 1: Write failing tests:** store `hasPermission` true/false and `clear`; `ProtectedRoute` renders spinner while `!loaded`, redirects without profile, redirects when permission missing, renders children when allowed; `apiClient` request interceptor adds the bearer token and the 401 response interceptor signs out and clears the store (mock `supabaseClient`); `LoginPage` calls `signInWithPassword` with the form values, shows the error text on failure, navigates on success.
- [ ] **Step 2: Run** `npm install` then `npm test` in `PMS/pms-web`. Expected: tests FAIL (modules missing).
- [ ] **Step 3: Implement** the scaffold; dependencies = the `sms-web` set limited to those listed in Tech Stack (no maps, charts, xlsx, flow, mammoth); scripts `dev` (`vite --port 5174`), `build` (`tsc -b && vite build`), `lint`, `test` (`vitest run`).
- [ ] **Step 4: Run** `npm test && npm run build && npm run lint`. Expected: all PASS / exit 0.
- [ ] **Step 5: Commit** `feat(pms-web): scaffold app with supabase login and /me session bootstrap`.

### Task 6: App shell, navigation and home

**Files:**
- Create: `src/components/AppLayout.tsx`, `src/components/PageSkeleton.tsx`, `src/features/home/HomePage.tsx`, `src/features/home/api.ts`, `src/lib/navigation.ts`
- Modify: `src/App.tsx` (routes, lazy loading)
- Test: `src/lib/navigation.test.ts`, `src/components/AppLayout.test.tsx`, `src/features/home/HomePage.test.tsx`

**Interfaces:**
- Produces: `navigation.ts` exporting `NAV_GROUPS: { label: string; items: { path: string; label: string; permission?: string; enabled: boolean }[] }[]` following `docs/architecture/02-architecture.md` / `docs/feature-recommendations.md` §3.1: groups Home, Planning, Work Orders, Items & BOM, Warehouse, Quality, Shipping, Costing, Reports, Admin. In this plan only `Home` and `Admin` items are `enabled: true`: `/` (Home), `/admin/factories` (`ORG_VIEW`), `/admin/staff` (`STAFF_VIEW`), `/admin/roles` (`STAFF_VIEW`). Disabled groups are not rendered. `visibleNav(hasPermission): NAV_GROUPS` filtering by permission and `enabled`.
- Produces: `AppLayout` (drawer navigation from `visibleNav`, top bar with the user's name, a user menu with Logout → `supabase.auth.signOut()`, and a light/dark toggle persisted in `localStorage`) wrapping routed pages.
- Produces: `HomePage` v1 with three cards fed by `GET /factories` and `GET /warehouses` counts and the user's grants summary ("Your access": role, scope type, scope name per grant).

- [ ] **Step 1: Write failing tests:** `visibleNav` hides `/admin/staff` and `/admin/roles` without `STAFF_VIEW`, hides Admin → Factories without `ORG_VIEW`, never returns disabled groups; `AppLayout` renders only permitted links and the user name, Logout calls `signOut`; `HomePage` shows factory and warehouse counts and each grant line (mock `api`).
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement** the files above; routes: `/login` (public), `/` and `/admin/*` inside `ProtectedRoute` + `AppLayout` with per-route `requiredPermission`; unknown path → Home.
- [ ] **Step 4: Run** `npm test && npm run build && npm run lint`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add app shell, permission-filtered navigation and home`.

### Task 7: Factories and warehouses admin

**Files:**
- Create: `src/features/org/{types,api,hooks}.ts`, `FactoryListPage.tsx`, `FactoryFormDialog.tsx`, `FactoryDetailPage.tsx`, `WarehouseFormDialog.tsx`, `LegalEntityFormDialog.tsx`
- Modify: `src/App.tsx`
- Test: `src/features/org/FactoryFormDialog.test.tsx`, `FactoryListPage.test.tsx`, `FactoryDetailPage.test.tsx`

**Interfaces:**
- Consumes: backend endpoints `GET/POST /api/v1/legal-entities`, `GET/POST /api/v1/factories`, `GET /api/v1/factories/{id}`, `GET/POST /api/v1/factories/{id}/warehouses` with the DTO shapes of `OrgDtos.java` (`FactoryResponse{id,code,name,legalEntityId,address,timezone,active}`, `WarehouseResponse{id,factoryId,code,name,type,active}`, `LegalEntityResponse{id,code,name,registrationNo,active}`); warehouse types `RAW|WIP|FG|QUARANTINE|SCRAP|PACKAGING|MIXED`.
- Produces: `FactoryListPage` (MUI table; "New factory" and "New legal entity" buttons shown only with `ORG_MANAGE`; rows link to detail), `FactoryDetailPage` (factory info + warehouses table; "New warehouse" visible with `ORG_MANAGE`; a 404 from the API renders a "not found or no access" message), `FactoryFormDialog` (zod: code 1–30 chars, name required, legalEntityId required; legal entity select from the list).

- [ ] **Step 1: Write failing tests:** dialog validation (empty code/name/legal entity blocks submit; valid submit calls `api.createFactory` with the values); list shows rows and hides "New factory" without `ORG_MANAGE`; detail shows warehouses, shows the no-access message on a 404 response, and "New warehouse" posts `{code,name,type}`.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement** with TanStack Query hooks (invalidate lists after create) and notistack success messages.
- [ ] **Step 4: Run** `npm test && npm run build && npm run lint`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add factories, warehouses and legal entities admin`.

### Task 8: Staff, grants and roles admin

**Files:**
- Create: `src/features/staff/{types,api,hooks}.ts`, `StaffListPage.tsx`, `StaffFormDialog.tsx`, `StaffGrantsDialog.tsx`, `src/features/roles/RolesPage.tsx`, `src/features/roles/api.ts`
- Modify: `src/App.tsx`
- Test: `src/features/staff/StaffFormDialog.test.tsx`, `StaffListPage.test.tsx`, `StaffGrantsDialog.test.tsx`, `src/features/roles/RolesPage.test.tsx`

**Interfaces:**
- Consumes (Task 3 + slice 1 endpoints): `GET/POST /api/v1/staff`, `POST /api/v1/staff/{id}/deactivate|activate`, `GET/POST /api/v1/staff/{id}/grants`, `DELETE /api/v1/staff/{id}/grants/{grantId}`, `GET /api/v1/roles`, `GET /api/v1/factories`, `GET /api/v1/legal-entities`, `GET /api/v1/warehouses` (to choose scope targets).
- Produces: `StaffListPage` (table with status chip; "New staff" with `STAFF_MANAGE`; row actions Grants, Deactivate/Activate — the current user's own row has Deactivate disabled), `StaffFormDialog` (issuer, subject, fullName, email; zod validation), `StaffGrantsDialog` (list incl. revoked/expired with status, add grant: role select, scope type select, scope target select that changes with the type and is hidden for `ORG`, optional valid from/to; revoke button), `RolesPage` (read-only roles with permission chips).

- [ ] **Step 1: Write failing tests:** staff form validation and submit payload; list shows INACTIVE chip, own row's Deactivate disabled, Deactivate calls the API; grants dialog hides the target select for `ORG`, requires a target for other types, submits `{roleCode,scopeType,scopeId,validFrom,validTo}`, shows a revoked grant as revoked and offers no Revoke for it; roles page lists permissions.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement** with the same Query/notistack patterns as Task 7.
- [ ] **Step 4: Run** `npm test && npm run build && npm run lint`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add staff, grants and roles admin`.

### Task 9: Compose, docs and verification

**Files:**
- Modify: `PMS/docker-compose.yml` (add `pms-backend` and `pms-web` services built from their folders; `pms-backend` depends on healthy `pms-postgres`), `PMS/.env.example`, `PMS/README.md`, `PMS/pms-backend/README.md`, `docs/architecture/05-roadmap-and-base-code-plan.md` (Phase 1 marked complete with the test counts), `docs/architecture/02-architecture.md` §11 note if ports/services changed
- Create: `PMS/pms-web/README.md` (if not already complete)

- [ ] **Step 1: Update compose and docs.** `pms-web` exposed on host port 5174; document env vars and the bootstrap-admin flow end to end (create Supabase user → set `PMS_BOOTSTRAP_ADMIN_SUBJECT` → log in → create factories/staff).
- [ ] **Step 2: Verify config:** `docker compose -f PMS/docker-compose.yml config -q` exits 0.
- [ ] **Step 3: Run full verification:** backend `./mvnw -q test` (all `*Test` and `*IT` pass), frontend `npm test && npm run build && npm run lint`; confirm `git diff --stat <base> -- SMS` is empty and `grep -r "com.sms\|sms-web" PMS --include=*.java --include=*.ts --include=*.tsx` finds nothing.
- [ ] **Step 4: Commit** `docs(pms): mark phase 1 complete; compose and readme for pms-web`.

---

## Self-review notes

- **Spec coverage:** roadmap Phase 1 remainder — numbering (T1), outbox/inbox + dormant worker (T2), `pms-web` shell with login and admin for factories, staff, roles, scopes (T5–T8). T3 and T4 are the backend enablers the UI needs (`/me`, list endpoints, deactivation, CORS) that the roadmap did not list explicitly; they are required by "admin: factories, staff, roles, scopes". RLS decision remains deferred to Phase 2 per the roadmap.
- **Type consistency:** `StaffResponse`, `GrantResponse` (extended in T3), `FactoryResponse`, `WarehouseResponse`, `LegalEntityResponse` names match the slice-1 DTOs; frontend `Grant`/`StaffProfile` defined in T5 and reused in T6–T8; `OutboxMessage`/`OutboxSender`/`SendResult` defined once in T2.
- **Known risks:** T2 is the largest backend task (time-dependent dispatcher tests need an injectable `Clock`, provided in T1). Frontend login cannot be tested end to end against a real Supabase here; unit tests mock it and the manual verification step in T9 documents the flow. `npm install` of the frontend needs network access.
