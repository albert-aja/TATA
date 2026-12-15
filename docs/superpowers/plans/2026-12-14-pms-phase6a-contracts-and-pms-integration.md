# PMS Phase 6a: Contracts v1 & PMS Integration Module (`V26`)

> **Status:** Complete on `main` (2026-12-14). Code, unit/ArchUnit/ownership tests, and web UI build/lint/tests verified. Testcontainers `*IT` (`IntegrationApiIT`) compiled cleanly and awaits Docker Desktop.

## Scope

Vertical slice **6a** of **Phase 6 (Optional SMS ⇄ PMS Integration)** locks down the canonical `contracts/` v1 schemas + OpenAPI specification and implements the PMS side of bi-directional integration behind the standalone feature flag `pms.integration.enabled=false`:

1. **Canonical Contracts v1 (`contracts/`)**
   - `contracts/events/pms.shipment.dispatched.v1.schema.json` — strictly logistics-only (zero pricing, valuation, or tax fields per invariant **A5**).
   - `contracts/events/sms.goods.received.v1.schema.json` — SMS inbound receipt/variance acknowledgement payload.
   - `contracts/events/pms.cost.standard_revision.published.v1.schema.json` — standard cost revision snapshot broadcast.
   - `contracts/events/pms.cost.production_finalized.v1.schema.json` — finalized production lot/WO unit cost snapshot broadcast.
   - `contracts/events/pms.cost.correction_published.v1.schema.json` — approved cost correction / retroactive variance broadcast.
   - `contracts/openapi/integration-v1.yaml` — OpenAPI 3.1 contract for `/integration/v1/partners/handshake`, `/integration/v1/events`, `/integration/v1/shipments/{id}`, `/integration/v1/costs/digest`, and `/integration/v1/costs/{costRef}`.
   - Updated `contracts/README.md` status table to `Finalized (v1)`.

2. **Database Migration (`V26__integration_module.sql`)**
   - Added `integ.shipment_reconciliation` (`AWAITING_RECEIPT`, `MATCHED`, `VARIANCE_OPEN`, `ENTITY_MISMATCH`, `RESOLVED`) with unique `shipment_id`, partner tracking, variance/entity-mismatch details, and resolution audit metadata.
   - Seeded org-wide permissions `INTEG_VIEW` and `INTEG_MANAGE`, granted solely to `SUPER_ADMIN`. Zero `sms` references in PMS SQL.

3. **Platform Integration Plumbing & Cross-Module Ports (`com.pms.platform.integration`, `inventory`, `cost`)**
   - `IntegrationProperties` (`pms.integration.enabled=false` default, `partnerSecrets` / `PMS_INTEG_SECRET_*` env resolution, configurable HTTP timeouts & HMAC clock skew).
   - `HmacIntegrationAuth` — canonical v1 HMAC-SHA256 signing and constant-time verification (`X-Partner-Code`, `X-Integration-Timestamp`, `X-Integration-Signature`).
   - `HttpOutboxSender` — dispatches active partner outbox payloads over HTTP with HMAC headers when enabled.
   - `OutboxService` — preserves single unrouted outbox rows when standalone (`enabled=false` or zero active partners) and fans out per enabled partner otherwise.
   - `SecurityConfig` & `GlobalExceptionHandler` — permits `/integration/v1/**` for HMAC partner filter authentication and maps `AuthenticationException` to HTTP `401 UNAUTHORIZED`.
   - `ShipmentIntegrationPort` + `inventory/ShipmentIntegrationPortAdapter` — reuses internal `ShipmentService` helpers (`acknowledgeIntercompanyInternal`, `confirmReceiptInternal`, `findDetailInternal`) for variance checks, entity-mismatch flagging, and idempotent `IN_TRANSIT_OUT` confirmation.
   - `CostIntegrationPort` + `cost/CostIntegrationPortAdapter` — `JdbcTemplate` read queries over `cost.standard_cost_revision` and `cost.production_cost`, preserving `CostOwnershipTest` and `costRepositoriesAreOnlyUsedByCostServices`.
   - `IntegrationInboundService` & `IntegrationPartnerInboundController` (`/integration/v1/**`).
   - `IntegrationAdminService` & `IntegrationAdminController` (`/api/v1/integration/partners`, `/outbox`, `/outbox/{id}/replay`, `/reconciliations`, `/reconciliations/{id}/resolve`, all gated by `ScopeContext.isOrgWide`).

4. **PMS Web Admin UI (`PMS/pms-web/src/features/integration/`)**
   - Added `IntegrationPage` under `Admin → Integration` (`/admin/integration`, guarded by `INTEG_VIEW` & `orgWide: true`) displaying Partners, Outbox events with dead-letter replay (`INTEG_MANAGE`), and Shipment reconciliations with variance resolution (`INTEG_MANAGE`).
   - Registered routes and navigation tests (`navigation.test.ts`, `IntegrationPage.test.tsx`).

## Verification

- **PMS Backend (`PMS/pms-backend`):**
  - `.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"` → **111 tests run, 0 failures, 0 errors, 0 skipped** (`BUILD SUCCESS`, includes `StandaloneArchitectureTest` 27/27, all `*OwnershipTest`, `MigrationFilesTest`, `HmacIntegrationAuthUnitTest`, `ContractSchemasUnitTest`).
  - `.\mvnw.cmd test-compile` → **288 main + 113 test source files** compiled cleanly (`BUILD SUCCESS`; `IntegrationApiIT` and existing `*IT` await Docker Desktop).
- **PMS Web (`PMS/pms-web`):**
  - `npm run lint` → **0 errors**.
  - `npm run build` (`tsc -b && vite build`) → **1319 modules transformed**, clean build.
  - `npx vitest run --testTimeout=30000 --maxWorkers=2` → **66 test files passed, 286 tests passed**.
