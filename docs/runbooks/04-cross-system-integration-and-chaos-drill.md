# Runbook 04 — Cross-System Integration Onboarding, Chaos & Replay Drill (Phase 6d)

References: `docs/architecture/03-integration-contracts.md`, `contracts/openapi/integration-v1.yaml`, `PMS/ops/integration-verify-drill.ps1` / `.sh`.

---

## 1. Enablement & Secret Provisioning (Standalone Safe by Default)
Both PMS and SMS start strictly standalone (`pms.integration.enabled=false`, `sms.integration.enabled=false`) and fail closed (`HTTP 404`) on `/integration/v1/**` until explicitly enabled:

1. **Provision shared HMAC secret outside source control:**
   - PMS env: `PMS_INTEG_SECRET_SMS_CORE=<256-bit random secret>`
   - SMS env: `SMS_INTEG_SECRET_PMS_MAIN=<same 256-bit random secret>`
2. **Flip integration flags:**
   - PMS: `pms.integration.enabled=true`
   - SMS: `sms.integration.enabled=true`
3. **Register mutual partner records (Admin UIs `/admin/integration` & `/pms-integration`):**
   - PMS (`SUPER_ADMIN` / `INTEG_MANAGE`): register `SMS_CORE`, `baseUrl = http://<sms-host>:8080`, `secretRef = sms-core`, `enabled = true`.
   - SMS (`OWNER` / `PMS_INTEGRATION_MANAGE`): register `PMS_MAIN`, `baseUrl = http://<pms-host>:8081`, `secretRef = pms-main`, `enabled = true`.
4. **Immediate Rollback:** Toggle `enabled=false` on either partner record or set `.integration.enabled=false` to return `/integration/v1/**` to standalone mode without affecting factory dispatch, warehouse receiving, or POS/store operations.

---

## 2. Live Two-App Handshake & HMAC Chaos Drill
Run once both staging instances are reachable:

```powershell
$env:PMS_BASE_URL = "http://localhost:8081"
$env:SMS_BASE_URL = "http://localhost:8080"
$env:INTEG_SHARED_SECRET = "<shared-secret>"
./PMS/ops/integration-verify-drill.ps1
```

Linux/macOS:
```bash
PMS_BASE_URL=http://localhost:8081 SMS_BASE_URL=http://localhost:8080 \
  INTEG_SHARED_SECRET="<shared-secret>" ./PMS/ops/integration-verify-drill.sh
```

Verified checks:
- Signed `POST /integration/v1/partners/handshake` returns HTTP `200` on both PMS and SMS.
- Forged signature (`v1=0000...`) returns HTTP `401` on both PMS and SMS.
- Stale timestamp (`now - 600s > maxSkewSeconds`) returns HTTP `401` on both PMS and SMS.
- Signed `GET /integration/v1/costs/digest` returns HTTP `200` on PMS.

---

## 3. Operational Chaos & Replay Drills

| Drill | Simulation | Expected Outcome |
|---|---|---|
| **Duplicate Event Replay** | Re-POST identical `eventId` to `/integration/v1/events` | Both systems return `200` with `duplicate: true, status: "DUPLICATE"`; zero extra stock units or duplicate receipt postings. |
| **Unsupported Major Version** | POST `eventVersion: 2` | Both systems reject with HTTP `400` before mutating inbox/ledger; sender retries until dead-lettered for operator review. |
| **Out-of-Order Cost Arrival & Digest Reconcile** | Ingest `cost_version = 3` before `v2`, then ingest `v2` or invoke `POST /api/costs/reconcile` | `VERSION_GAP` alert opens on `v3` and auto-resolves to `RESOLVED` when `v2` arrives. Digest detects `COST_MISSING`, `COST_VERSION_BEHIND`, and `COST_HASH_MISMATCH`. |
| **Immutable Snapshot Hash Mismatch** | Re-deliver same `(source_cost_ref, cost_version)` with fresh `eventId` & altered `content_hash` | Snapshot row is never mutated (DB trigger + conflict skip); `COST_HASH_MISMATCH` alert is raised cleanly. |
| **Receipt Variance & Entity Mismatch** | Receive partial/rejected qty or mismatched `transfer_type`/`legal_entity_ref` | PMS transitions `integ.shipment_reconciliation` to `VARIANCE_OPEN` or `ENTITY_MISMATCH` without silent stock corruption. |
| **Outbox Dead-Letter Replay** | Stop SMS/PMS briefly -> outbox hits `DEAD`; call replay endpoint after recovery | `replay` accepts `FAILED`/`DEAD` only (`SENT` returns `409 Conflict`), resets `attempts = 0` & `status = PENDING`. Check health endpoint `/api/v1/pms-integration/health` and `/api/v1/ops/health-summary` return `HEALTHY`. |

---

## 4. Coordinated Backup/Restore & Pre-Cutover Gate
1. Execute `PMS/ops/backup-postgres.ps1` and `PMS/ops/restore-drill.ps1` (Runbook 01) plus SMS database restore drill in staging; confirm post-restore integration outbox/inbox counts and ledger zero-mismatch reconciliation.
2. Run full Testcontainers integration suites (`.\mvnw.cmd test`) on CI/staging with Docker running.
3. Archive clean external penetration test sign-off covering staff JWT boundaries, `/integration/v1/**` HMAC enforcement, and `COST_*`/`MARGIN_*` redaction before pilot cutover.
