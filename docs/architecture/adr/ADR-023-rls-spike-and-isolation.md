# ADR-023 — Row-Level Security (RLS) Spike and Isolation Boundaries

> Status: **Accepted (Conditional Go — pending Docker/staging execution of `RlsSpikeIT`)** · Date: 2026-12-16 · Related: ADR-017, [11-non-functional-and-security.md §4.2](../11-non-functional-and-security.md), [14-revised-roadmap.md A8](../14-revised-roadmap.md)

## 1. Context

Decision **T-2** / **A8** required a time-boxed RLS spike validating real access isolation and security boundaries across the 10-point acceptance list in doc 11 §4.2, rather than merely checking whether RLS can be enabled. Meanwhile, PMS Phases 1–6 have shipped on `main` using service-layer scope enforcement (`ScopeGuard`, `ScopeService`, `ScopedSpec`, and per-module `*IsolationIT` suites).

Artifacts produced by this spike:
- Standalone SQL policy & role prototype: `PMS/ops/rls-spike/rls_spike.sql`
- Automated Testcontainers + HikariCP verification: `PMS/pms-backend/src/test/java/com/pms/security/RlsSpikeIT.java`

## 2. Decision: **Conditional Go**

Keep **`ScopeGuard` / `ScopedSpec` service-layer enforcement as the primary, mandatory authorization boundary** (tested independently via `*IsolationIT`), and **adopt Postgres RLS as defense-in-depth** for scoped operational schemas (`inv.*`, `wo.*`, `qc.*`, `cost.*`, `proc.*`, `approval.*`) **under the following conditions** before enabling in staging/production:

1. **Separate DB roles:** Flyway migrations and table ownership stay under a migration role; `pms-backend` runtime connects as a dedicated `pms_app` role (`NOSUPERUSER NOBYPASSRLS`) with `FORCE ROW LEVEL SECURITY` on all scoped tables.
2. **Transaction-local scope publication:** Application transactions publish `set_config('pms.factory_ids', ..., true)` (`is_local = true`) via a single transaction interceptor, and background jobs (`ExpiryJobService`, `ReorderJobService`, `IdempotencyPurgeJob`, `OutboxDispatcher`) set an explicit, audited system scope.
3. **Gate before C3a/C3b:** Run `RlsSpikeIT` and `EXPLAIN (ANALYZE, BUFFERS)` latency benchmark in Docker/staging to confirm zero pool leakage and < 10% p95 overhead before turning `FORCE ROW LEVEL SECURITY` on in staging.

## 3. Ten-Point Acceptance Checklist (doc 11 §4.2)

| # | Criterion | Spike Design & Result |
|---|---|---|
| 1 | **Role model** | `rls_spike.sql` defines `pms_app` (`NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS`) + `FORCE ROW LEVEL SECURITY`. `RlsSpikeIT` asserts `ALTER TABLE ... DISABLE ROW LEVEL SECURITY` fails with `DataAccessException`. |
| 2 | **Fail closed** | `platform.current_factory_scope()` returns `ARRAY[]::uuid[]` when `pms.factory_ids` is unset or empty; `factory_id = ANY(ARRAY[]::uuid[])` evaluates to zero rows. `RlsSpikeIT` verifies unscoped `SELECT` returns `0`. |
| 3 | **Connection-pool leakage** | Uses `set_config('pms.factory_ids', ..., true)` (`is_local = true`) so PostgreSQL resets the GUC automatically on commit or rollback. `RlsSpikeIT` exercises a `maximumPoolSize=1` `HikariDataSource` across scoped tx -> commit -> unscoped tx and confirms `0` rows after commit. |
| 4 | **Policy coverage per operation** | `USING` + `WITH CHECK` on `inv.stock_balance`, `wo.work_order`, `cost.production_cost`; `inv.stock_ledger` has `SELECT` + `INSERT` policies only (append-only). `RlsSpikeIT` asserts cross-factory `INSERT` into Factory B while scoped to Factory A fails. |
| 5 | **Bypass & leak paths** | Views must use `security_invoker = true` (Postgres 15+); no `SECURITY DEFINER` query helpers; cross-factory existence via FK/unique errors mitigated by UUID PKs and `ScopeGuard` 404 responses prior to DB write. |
| 6 | **Scope semantics** | `ScopeService` resolves `ORG` / `LEGAL_ENTITY` / `FACTORY` / `WAREHOUSE` grants server-side into `ScopeContext` (`factoryIds`), never from client headers/claims. Revoked/expired grants take effect on the next request. |
| 7 | **Independent layers** | Existing `*IsolationIT` suites validate `ScopeGuard` alone with RLS disabled; `RlsSpikeIT` validates Postgres RLS alone with `ScopeGuard` bypassed via raw `JdbcTemplate` as `pms_app`. |
| 8 | **Adversarial tests** | Out-of-scope IDs return `404` (never `403`); `IdempotencyService` binds keys to `principal_id` (`409 IDEMPOTENCY_KEY_REUSED`); `RlsSpikeIT` tests cross-factory insert rejection and single-connection pool reuse. |
| 9 | **Performance** | `factory_id` is indexed on scoped tables; `rls_spike.sql` includes `EXPLAIN (ANALYZE, BUFFERS)` verification. **Pending live run:** p95 overhead (< 10% target) must be measured on staging/Docker before rollout. |
| 10 | **Operations** | Flyway runs under migration owner; `pg_dump` / PITR preserves RLS policies; CI/ArchUnit rule to require policy or explicit exemption on new scoped tables is queued with **A6 CI**. |

## 4. Residual Risks

1. **Docker/staging execution pending:** `RlsSpikeIT` compiles and is ready, but could not execute in this environment because Docker Desktop is not running. Must pass in CI/Docker before **C3a** internal security validation.
2. **Warehouse-level sub-factory grants:** `rls_spike.sql` scopes at `factory_id`; users restricted to a single warehouse inside a shared factory still rely on `ScopeGuard` / `ScopedSpec` unless a `warehouse_id` GUC (`pms.warehouse_ids`) is also added for `inv.*` tables.
3. **Runtime migration required for full rollout:** Adopting `pms_app` across all tables requires splitting `PMS_DB_USER` (runtime `NOBYPASSRLS`) from `spring.flyway.user` (migration owner) in `docker-compose.yml` and staging config.
