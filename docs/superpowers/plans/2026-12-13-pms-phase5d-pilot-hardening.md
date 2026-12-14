# PMS Phase 5d — Pilot Hardening, Backups & Runbooks Summary

**Date:** 2026-12-13  
**Branch:** `main`  
**Scope:** Single-factory pilot operational hardening — CORS header fixes for idempotent commands, HTTP security headers, request correlation ID MDC filter, graceful shutdown & Actuator readiness/liveness probes, org-wide system health API & Admin UI, container persistence & healthchecks, PostgreSQL backup/restore-drill/smoke/k6 load-test scripts, and operational runbooks.

## 1. Migration (`V25__pilot_hardening.sql`), Security, CORS & Correlation ID
- Seeded `OPS_VIEW` permission (`SUPER_ADMIN` only, org-wide scope).
- `SecurityConfig.java`: permitted `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`; configured `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, and `Referrer-Policy: no-referrer`; allowed `Idempotency-Key` & `X-Correlation-Id` in CORS preflight and exposed `X-Total-Count`, `X-Correlation-Id`, `Content-Disposition`.
- `CorrelationIdFilter.java` (`@Order(Ordered.HIGHEST_PRECEDENCE)`): validates/generates `X-Correlation-Id`, binds `correlationId` in SLF4J MDC, sets response header, and clears MDC in `finally`.
- `application.yml`: configured `server.shutdown: graceful` (`20s` phase timeout), Hikari pool bounds (`PMS_DB_POOL_MAX=20`, `PMS_DB_CONN_TIMEOUT_MS=5000`), `management.endpoint.health.probes.enabled=true` + `show-details: when_authorized`, and `[cid=%X{correlationId:-none}]` console pattern.

## 2. Operational Health (`com.pms.platform.ops`) & Admin UI (`features/ops`)
- `OpsHealthDtos.java`, `OpsHealthService.java`, `PmsOperationalHealthIndicator.java`, `OpsHealthController.java`:
  - `GET /api/v1/ops/health-summary` (`OPS_VIEW` + `ScopeContext.isOrgWide("OPS_VIEW")`): reports `overallStatus` (`HEALTHY`, `DEGRADED`, `DOWN`), database connectivity, Flyway migration version, attachment storage writability, `integ.outbox_event` metrics (`pending`, `failed`, `dead`, `sent`), and recent `platform.job_run_log` executions.
  - `PmsOperationalHealthIndicator` contributes database and storage readiness to `/actuator/health`.
- Web (`PMS/pms-web/src/features/ops/`): added `System health` nav link (`/admin/ops`, `OPS_VIEW` + `orgWide`) under `Admin`, `OpsHealthPage.tsx`, and `OpsHealthPage.test.tsx`.

## 3. Containers, Ops Automation & Runbooks
- Hardened `PMS/pms-backend/Dockerfile` (`mkdir -p /var/lib/pms/attachments`, `PMS_STORAGE_LOCAL_DIR`, Actuator `HEALTHCHECK`), `PMS/docker-compose.yml` (`pms-attachments` named volume, backend `healthcheck`, `pms-web` `condition: service_healthy`), and `PMS/.env.example`.
- Added `PMS/ops/`: `backup-postgres.sh`/`.ps1`, `restore-drill.sh`/`.ps1` (SHA-256 check, isolated `pms_restore_drill` restore, Flyway check, `inv.stock_ledger` vs `inv.stock_balance` zero-mismatch reconciliation, RTO timing, cleanup), `smoke-test.sh`/`.ps1`, and `load-test-k6.js` (doc 11 §1.1 thresholds).
- Added `docs/runbooks/`: `01-backup-and-dr-drill.md`, `02-incident-response-and-security.md`, `03-pilot-cutover-and-hypercare.md`.

## 4. Verification
- **Backend unit/ArchUnit/ownership (`.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"`):** 109 tests run, 0 failures, 0 errors, 0 skipped (`StandaloneArchitectureTest` 27/27, all `*OwnershipTest`, `MigrationFilesTest`, `CorrelationIdFilterUnitTest`, `OpsHealthSummaryUnitTest`, etc.).
- **Backend compile (`.\mvnw.cmd test-compile`):** 277 main + 110 test source files compiled cleanly (`CorsIT` and `OpsHealthApiIT` await Docker Desktop).
- **Web (`npm run lint`, `npm run build`, `npx vitest run --testTimeout=30000 --maxWorkers=2`):** 0 lint errors, clean production build (`1316 modules transformed`), 65 test files / 283 tests passed.
- **PowerShell ops scripts:** `backup-postgres.ps1`, `restore-drill.ps1`, `smoke-test.ps1` syntax-verified via `System.Management.Automation.Language.Parser`.
