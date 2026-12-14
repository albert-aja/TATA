# Runbook 02 — Incident Response & Security Operations

Reference: `docs/architecture/11-non-functional-and-security.md` §4.

## 1. Response Workflow (Detect → Contain → Assess → Notify → Recover → Review)
1. **Detect:** Alert from `/actuator/health/readiness`, `/api/v1/ops/health-summary` (`DEGRADED` / `DOWN`), proxy 5xx rate spike, outbox `DEAD > 0`, or stock ledger reconciliation mismatch.
2. **Contain:**
   - **Compromised user or lost mobile device (compensating control while MDM is deferred):**
     1. Deactivate the staff profile via `Admin → Staff` (or `POST /api/v1/staff/{id}/deactivate`).
     2. Disable/revoke the corresponding user session in Supabase Auth. Queued offline mobile commands will immediately receive `401` / `PERMISSION_REVOKED`.
   - **Integration partner outage / storm (Phase 6+):** Set `integ.integration_partner.enabled = false` or toggle `pms.integration.enabled=false`.
3. **Assess:**
   - Correlate failing requests via the response `X-Correlation-Id` header and `[cid=...]` log entries.
   - Query `audit.audit_log` and `inv.stock_ledger` (append-only) to determine exact scope of affected documents or stock keys.
4. **Notify:** Notify application owner, factory supervisor, and legal/compliance contact if personal data (`iam.staff_profile`, attachments) was exposed.
5. **Recover:** Fix forward via additive migration or corrective operational document (`inv.adjustment` / reversal); only invoke PITR restore if corrupted pre-cutoff and agreed in go/no-go rollback path.
6. **Review:** Record timeline, root cause, and corrective actions within 5 business days.

## 2. External Penetration Test Entry Criteria (Mandatory Before UAT)
1. Release candidate frozen and deployed to staging with **2 factories and 2 legal entities** of synthetic data (never real personal/production data).
2. `GET /api/v1/ops/health-summary` reports `HEALTHY`, `/actuator/health/readiness` returns `UP`, and `CorsIT` + `*IsolationIT` suites pass.
3. At least 6 synthetic test accounts provisioned across roles (`SUPER_ADMIN`, `FACTORY_MANAGER`, `VIEWER`, and limited-scope operators).
4. Dormant integration delivery verified disabled (`pms.integration.enabled=false`).
5. Technical contact on call, staging window agreed, rules of engagement & NDA signed.
