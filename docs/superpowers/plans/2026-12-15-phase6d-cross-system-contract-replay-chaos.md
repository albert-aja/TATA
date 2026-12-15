# Phase 6d: Cross-System Contract, Replay & Chaos Verification — Implementation Summary

> **Status:** Implemented on `main` (2026-12-15)  
> **Architecture references:** `docs/architecture/03-integration-contracts.md` (§4.5–§4.11, §5, §6), `docs/architecture/05-roadmap-and-base-code-plan.md` (Phase 6), `docs/architecture/14-revised-roadmap.md` (§2, B10)

---

## 1. Scope Implemented

### 1.1 Contracts v1 Finalization (`contracts/`)
- **Envelope wire alignment (`contracts/events/envelope.schema.json`):** Removed `"organizationId"` from `"required"` (kept optional in `"properties"`) so both PMS `HttpOutboxSender` and SMS `HttpIntegrationOutboxSender` payloads match the schema verbatim.
- **Added missing v1 event schemas:**
  - `contracts/events/pms.shipment.cancelled.v1.schema.json` (zero financial/pricing/tax properties per A5)
  - `contracts/events/sms.goods.rejected.v1.schema.json`
- Updated `contracts/README.md` to track all 8 JSON Schema files (`envelope` + 7 `*.v1.schema.json`) and two-sided contract test gates.

### 1.2 Chaos & Replay Fixes + Integration Health (`SMS/core-backend`)
- **`CostSnapshotIngestionService`:**
  - Preserved `scope` (`LOT` vs `UNIT`) on `ACTUAL` `pms.cost.correction_published` events instead of hardcoding `"LOT"`, storing per-serial rows when `units[]` are provided.
  - Auto-resolved open `VERSION_GAP` and `COST_MISSING` alerts in `mfg_cost_reconciliation_alert` once the missing snapshot version arrives.
  - Handled natural-key conflict (`on conflict ... do nothing` returning `0`): preserved existing snapshot ID without inserting duplicate element rows and emitted `COST_HASH_MISMATCH` alert when a fresh `eventId` attempts to alter `content_hash`.
  - Incremented `alertsCreated` accurately for `COST_HASH_MISMATCH` inside `reconcileWithPartnerDigest`.
- **`IntegrationOutboxService` + `IntegrationDtos` + `IntegrationAdminController`:**
  - Added strict `ConflictException` (`409`) status guard on `replay(UUID)` so only `FAILED` or `DEAD` outbox rows can be replayed (`attempts = 0, status = 'PENDING'`).
  - Added `GET /api/v1/pms-integration/health` (`PMS_INTEGRATION_VIEW`) returning `IntegrationHealthResponse` (`integrationEnabled`, outbox counts by status, `openCostAlerts`, `HEALTHY` / `DEGRADED`).

### 1.3 Automated Contract, Replay & Chaos Tests (Zero-Docker)
- **PMS (`PMS/pms-backend`):**
  - Expanded `ContractSchemasUnitTest` to assert all 8 schema files, verify wire envelopes/payloads against schema `required` arrays, and enforce A5 zero-finance properties on shipment schemas.
  - Added `IntegrationChaosAndReplayUnitTest`: standalone `404` guard, HMAC missing-header/stale-timestamp/tampered-body/disabled-partner rejections, `eventVersion != 1` guard, duplicate `sms.goods.received` replay idempotency, `ENTITY_MISMATCH` & `sms.goods.rejected` (`VARIANCE_OPEN`) reconciliation, `OutboxDispatcher` `FAILED` backoff & `DEAD` transition at attempt 5, and `IntegrationAdminService.replayOutbox` `409 Conflict` guard.
- **SMS (`SMS/core-backend`):**
  - Added `ContractSchemasAndWireCompatibilityTest`: independent SMS-side schema & wire compatibility assertions across all 8 JSON Schema files and A5 shipment checks.
  - Added `IntegrationChaosAndReplayTest`: standalone `404` guard, HMAC chaos rejections, `v1` handshake coverage, `eventVersion != 1` rejection, duplicate `pms.shipment.dispatched` inbox idempotency, out-of-order `v3` -> late `v2` `VERSION_GAP` creation & auto-resolution, duplicate natural-key hash mismatch protection, `UNIT`-scoped `pms.cost.correction_published`, live local `HttpServer` signed `RestClient` digest reconciliation (`COST_MISSING`, `COST_VERSION_BEHIND`, `COST_HASH_MISMATCH`), `IntegrationOutboxService.replay` conflict/health guards, and `IntegrationOutboxDispatcher` `DEAD` transition at attempt 8.

### 1.4 Cross-System Live Drill Scripts & Runbook
- Added `PMS/ops/integration-verify-drill.ps1` and `PMS/ops/integration-verify-drill.sh` exercising mutual `POST /integration/v1/partners/handshake` (HTTP 200), forged-signature & stale-timestamp `401` rejections on both PMS and SMS, and `GET /integration/v1/costs/digest` (HTTP 200).
- Added `docs/runbooks/04-cross-system-integration-and-chaos-drill.md` covering partner onboarding/rollback, live handshake/HMAC drill, replay/chaos verification table, coordinated staging DB backup/restore drill, and pre-cutover security/pen-test sign-off checklist.

---

## 2. Verification Summary
- **PMS Backend (`PMS/pms-backend`):**
  - `.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"` -> **Tests run: 115, Failures: 0, Errors: 0, Skipped: 0 (`BUILD SUCCESS`)**.
  - `.\mvnw.cmd test-compile` -> **288 main + 114 test files compiled cleanly (`BUILD SUCCESS`)** (`*IT` & `SsccTest` await Docker Desktop).
- **SMS Backend (`SMS/core-backend`):**
  - `.\mvnw.cmd test "-Dtest=!*IntegrationTest,!SmsBackendApplicationTests"` -> **Tests run: 269, Failures: 0, Errors: 0, Skipped: 0 (`BUILD SUCCESS`)**.
  - `.\mvnw.cmd test-compile` -> **683 main + 54 test files compiled cleanly (`BUILD SUCCESS`)** (`*IntegrationTest` await Docker Desktop).
- **Ops Drill Script (`PMS/ops/integration-verify-drill.ps1`):** PowerShell AST parser check -> **0 syntax errors**.
