# 11 — Non-functional Requirements, Environments and Security

> Status: **Proposed — targets are initial assumptions to confirm with the pilot factory's real volumes (doc 12 §5).** Date: 2026-12-12. Numbers below are starting targets, chosen to be measurable and revisited after the first load test and again after pilot month one. Nothing here is measured yet.
> Change types: **DOC** · **CFG** (deployment/config) · **BE** · **MOB**.

## 1. Performance and scalability

### 1.1 Initial targets (single factory pilot, assumptions marked)

| Area | Target | Basis / assumption |
|---|---|---|
| API latency (server time, excluding network) | p50 < 150 ms, p95 < 500 ms for reads; p95 < 800 ms for stock-posting writes; p99 < 2 s | typical for modular monolith on one DB |
| Concurrent users | 50 concurrent web+mobile users, 200 registered staff per factory (assumption) | one pilot factory |
| Mobile sync volume | 30 devices, each up to 500 queued commands after a full shift offline; drain at ≥ 20 commands/s per device with no failure of other users | from doc 02 §10 offline design |
| Inventory posting throughput | 20 postings/s sustained, 100/s burst for 1 minute, each posting up to 50 ledger rows; no deadlocks (ordered locking, 04 §6) | peak receiving + issuing |
| Event processing | 50 events/s produced, delivery lag p95 < 30 s when partner is up; 10 000-event backlog drains in under 15 min | outbox design (dormant until Phase 6) |
| Report generation | Standard operational reports < 5 s for one month of data per factory; inventory valuation / stock tie-out < 30 s; larger exports run asynchronously | |
| Availability (pilot) | 99.5% monthly during working hours, planned maintenance outside shifts | pilot-grade, not enterprise SLA |
| Data volume (estimate) | 20 000 ledger rows/day at the above peak profile → about 7 M rows/year/factory; balance table is proportional to distinct (bin, item, lot) keys, expected < 500 000 | confirm with pilot |

### 1.2 Strategy
- **Indexing:** every foreign key and every scope filter column (`factory_id`, `warehouse_id`) is indexed; ledger indexes on `(item_id, occurred_at)`, `(warehouse_id, occurred_at)`, `(source_doc_type, source_doc_id)`, `command_id`. Add an index only with a query that needs it; review slow queries (> 500 ms) weekly during the pilot (`pg_stat_statements`).
- **Retention:** ledger, audit and documents are kept for the life of the system by default (legal retention may require more; confirm with the company, doc 07). Operational tables with no audit value are purged: idempotency keys 90 days, notifications 90 days, delivery logs 180 days, device local history 30 days.
- **Archiving:** not before measured need. Trigger to design archiving: ledger table over **50 M rows** or backup/restore time over 70% of the RTO below.
- **Partitioning:** **not introduced now.** Trigger: `stock_ledger` over 50 M rows **or** vacuum/index maintenance windows exceeding 30 min **or** p95 posting latency above target with the index plan exhausted. First choice then is range partitioning by `occurred_at` (monthly), applied by migration with data copy; designed so that `stock_balance` is unaffected.
- **Rate limiting (reverse proxy, nginx):** initial limits per client IP: 20 requests/s sustained with bursts of 60 on `/api/`; 5 requests/s on authentication-adjacent paths; mobile sync endpoints allowed 50 requests/s per device identity. Tune after the first load test; the application itself does not rate-limit.
- **Load test:** a repeatable test (Gatling or k6) of the posting service and the mobile drain scenario runs in staging before the pilot and after each release that touches posting; thresholds above are the pass criteria.

## 2. Backup and disaster recovery

| Item | Target |
|---|---|
| Database backup | Continuous WAL archiving + daily full base backup |
| Retention | 14 days of point-in-time recovery; daily fulls kept 35 days; monthly full kept 12 months |
| **RPO** | ≤ 5 minutes (data loss window) |
| **RTO** | ≤ 4 hours to a working system in a new environment (pilot); aim 1 hour after hardening |
| Point-in-time recovery | Required (inventory is a ledger; a bad deployment or user error must be recoverable to a chosen minute) |
| Attachments (photos, documents) | Object storage versioning + daily replication; RPO 24 h |
| Restore test | **Quarterly drill** into staging; after each drill record elapsed time and the reconciliation result (`/stock/reconcile` shows zero mismatches). Before pilot go-live at least one successful drill; a failed drill blocks go-live |
| Responsibilities | Named backup owner and deputy (infrastructure), application owner confirms data after restore, product owner approves DR declaration. The runbook lists who does what and phone tree. Exact names are a deployment decision |
| Secrets backup | Secrets live in the secret manager with its own backup; never in database backups or images |

## 3. Environments, deployment and release

| Env | Purpose | Data | Deploy |
|---|---|---|---|
| **dev** | Developers, local Docker Compose (own PMS Postgres on 5433) | Synthetic | Any commit, manual |
| **staging** | Pre-production, same topology and sizing class as production, own Supabase project (or isolated test users) | Masked or synthetic; **never production personal data** | Automatic on merge to `main` after tests |
| **production** | Live | Real | Manual approval by the release owner after staging checks |

- **Configuration:** environment variables / secret manager only (existing: `PMS_DB_URL`, `PMS_JWT_ISSUER`, `PMS_JWKS_URI`, …). `.env.example` documents keys without values; real values never committed.
- **Secrets:** stored in the platform's secret manager (or an encrypted store chosen by infrastructure); injected at deploy time; rotated at least yearly and on staff exit; the mobile app contains **only** the public Supabase URL and publishable key, never a service key. CI logs mask secrets; secret scanning runs in CI.
- **Database migrations:** Flyway only, forward-only, run by the application at deploy under a migration user; destructive changes split into expand → migrate → contract releases; every migration is applied to a copy of staging data first.
- **CI/CD:** on each PR: backend `./mvnw test` (Testcontainers), web lint, test and build, mobile `flutter analyze` and `flutter test`, contract schema validation, secret scan, dependency scan. On `main`: build images, deploy to staging, smoke tests, then wait for approval for production.
- **Deployment approval:** production needs the release owner and application owner sign-off, a recorded change note, and a passing staging smoke test.
- **Rollback:** application: redeploy the previous image (kept for at least 5 releases). Database: forward-fix by default; when a migration cannot be fixed forward, restore to the pre-deploy point-in-time (RPO above). Every release states its rollback path in the change note.
- **Mobile release:** internal distribution via MDM (or managed Google Play / TestFlight) for the pilot; signed builds from CI only. A **minimum supported version** is held server-side; versions below it get `426 UPGRADE_REQUIRED` and a blocking update screen. **Force upgrade** is used for security fixes and breaking API changes; non-critical updates are "soft prompts". Queued offline commands survive an upgrade (doc 08 §4).
- **Support window for API:** the previous mobile version keeps working for 60 days after a release unless a security fix requires otherwise.

## 4. Security and audit

### 4.1 Threat model (to be completed with a workshop before the pilot)
Assets: inventory ledger integrity, scope isolation between factories and legal entities, staff identities, production data, QC photos. Principal threats to analyse and test:

| # | Threat | Mitigation / test |
|---|---|---|
| T1 | Customer token used on staff API | `principal_type` + local profile checks; tests present a customer token to every staff endpoint (exists for Phase 1) |
| T2 | Cross-factory / cross-legal-entity data access | Data-layer scope guard, 404 for out of scope, isolation matrix per endpoint (exists for item and inventory; must cover every new endpoint). **Legal-entity boundary tests added** (doc 14 C3a) |
| T3 | Privilege escalation (self-grant, role edit, approver = requester) | Tests: non-admin cannot create/alter grants or roles; last-admin protection (exists); four-eyes (adjustments exist, approvals doc 09) |
| T4 | Replay or tampering of commands (offline queue, double posting) | Idempotency (doc 08), ledger natural key, server-side recheck of permission at send time |
| T5 | Stolen or lost device with queued data | Encrypted local store, remote wipe via MDM, token revocation (deactivation), app lock |
| T6 | Insider changes stock without trace | Append-only ledger and audit, approvals, reconciliation, audit retention |
| T7 | Injection, deserialisation, dependency vulnerabilities | Parameterised queries only, dependency and container scanning in CI |
| T8 | Secrets leakage in repo, logs, client apps | Secret scan, masked logs, no secrets in clients |
| T9 | Integration abuse (spoofed partner events) | Signed events, partner credentials, replay window (doc 08 §3) |
| T10 | Denial of service on posting endpoints | Proxy rate limiting, short DB lock timeouts, bounded page sizes |

### 4.2 RLS and independent validation
Decision ADR-017 (no RLS for `inv.*` in Phase 2) is **kept for build**, but the **RLS spike moves earlier**: a time-boxed spike (1–2 weeks) to run **now**: Phase 3 already added `wo.*`, so the spike is overdue and must finish before Phase 4 adds cost schemas. **Decision T-2 (2026-12-12): the spike must validate real access isolation and security boundaries, not just that RLS can be switched on.** Whether or not RLS is adopted, backend authorization and RLS (if present) are tested **independently**: hiding a record in the web client is never counted as access control.

**Spike acceptance list (every item needs a written result; the outcome is a go/no-go ADR with residual risks):**

1. **Role model.** The application connects as a role that is **not** the table owner, **not** superuser and **without `BYPASSRLS`**; tables use `FORCE ROW LEVEL SECURITY`; migrations run under a separate role. Test: the application role cannot disable or alter a policy.
2. **Fail closed.** With no scope variable set (or an empty one), every read returns zero rows and every write is denied. Background jobs and system tasks set an explicit, audited system scope; they never run unscoped.
3. **Connection-pool leakage.** Scope is set per transaction (`set_config(..., is_local = true)`), never per session. Tests with the **real pool**: the same connection serves user A then user B; a request without a transaction; an exception path; a nested `REQUIRES_NEW` transaction; an async/scheduled task. No residual scope may remain after commit, rollback or failure.
4. **Policy coverage per operation.** SELECT (`USING`), INSERT and UPDATE (`WITH CHECK`), UPDATE and DELETE (`USING`). A user cannot insert a row into another factory, cannot change `factory_id` or `warehouse_id` to move a row out of scope, cannot update or delete rows outside the scope, and the ledger stays append-only.
5. **Bypass and leak paths.** Views (`security_invoker`), `SECURITY DEFINER` functions, triggers, foreign-key and unique-constraint errors that reveal that a row exists in another factory, counts and aggregates, `COPY`, prepared statements, sequences, error messages and logs. Result: no cross-scope information leaves the database.
6. **Scope semantics.** ORG, LEGAL_ENTITY, FACTORY and WAREHOUSE grants; several grants on one user; **cross-factory and cross-legal-entity** cases (a user of legal entity A sees nothing of entity B unless granted); a grant revoked or expired takes effect on the next request; scope is derived on the server and never read from a client header, claim or parameter.
7. **Independent layers.** (a) API tests with RLS **disabled**: the service-layer guard alone isolates data. (b) SQL tests with RLS **enabled** and the service guard bypassed (raw SQL as the application role with a crafted scope): RLS alone isolates data. (c) Both enabled: identical results; any divergence fails the build. Neither layer is allowed to carry the other.
8. **Adversarial tests.** A valid token for factory B tries the IDs of factory A (expects 404); attempts to inject through the scope value; very large scope lists; UUID guessing; replay of another user's `Idempotency-Key`; concurrent requests of different users on one connection pool.
9. **Performance.** Posting and list latency with RLS versus without: the overhead stays inside the doc 11 §1 targets (guideline: under 10% at p95); `EXPLAIN` shows policies use indexes.
10. **Operations.** Flyway and Testcontainers work with policies; backup and restore preserve policies; an ArchUnit/SQL test fails the build when a new table in a scoped schema has neither a policy nor an explicit exemption.

Exit: go (adopt for `inv.*` and later schemas), no-go (keep service-layer enforcement, document why) or conditional go, with the failed items listed. The result feeds C3a and the external test scope.

### 4.3 Security validation plan
- **Authorization test matrix** extended to every endpoint: permission missing (403), out of scope (404), right permission at wrong scope, cross-legal-entity, revoked grant, deactivated staff.
- **Privilege-escalation tests:** attempt to grant self a role, approve own document, bypass scope with crafted IDs, use another user's `Idempotency-Key`.
- **API security tests** in CI (OWASP ZAP baseline against staging).
- **External penetration test: mandatory before UAT (decision O-7b, 2026-12-12; supersedes the earlier "before production go-live" wording).** Performed by an independent party on a **feature-complete release candidate** deployed to staging with production-like configuration and synthetic data. **UAT may not start** until the report is delivered and every **high and critical** finding is fixed and retested; medium findings need an owner and a date. A feature added after the test triggers a targeted retest of the changed area. Scope, supplier options and scheduling are in §4.6. The internal validation above runs earlier so that the external test finds fewer issues. Supplier and date are pending (doc 07 P-5).
- **Mobile:** certificate pinning decision, root/jailbreak policy, local DB encryption, logout wipes data.
- **Incident response:** one-page runbook: detect (alerts), contain (disable staff profile / Supabase user, revoke tokens, disable integration partner), assess (audit log, ledger reconcile), notify (owner, legal if personal data), recover (backup), review. Contacts and severity levels defined before go-live.
- **Audit log retention:** audit and ledger kept for the life of the system (minimum 7 years unless the company's policy says otherwise; confirm); audit tables are append-only (privileges revoked, trigger) and included in backups.
- **Sensitive data handling:** staff name, email, employee number are personal data; no personal data in logs or event payloads beyond ids; QC photos may contain people — storage access by signed short-lived URLs only; data subject handling follows company policy; production exports are masked in lower environments.

### 4.4 Local mobile storage gap (resolved in A7)
> **Status (2026-12-16):** **Implemented on `main`.** Plaintext `FileCommandStore` has been removed and replaced by `EncryptedCommandStore` + `SecureQueueKeyStore` (`AES-256-GCM` with OS keystore key wrapping via `flutter_secure_storage`), automatic legacy `command_queue.json` migration + zero-fill shredding, tamper fail-closed (`CorruptedQueueException`), and queue + key wiping on explicit Sign out (while 401 token expiry preserves pending work for re-authentication). Physical Android device smoke verification remains before rollout.

Previously, the 2d shell stored its command queue as an unencrypted JSON file (`FileCommandStore`). Keeping the encrypted store ensures queued offline work is protected at rest before real stock data is processed on a device (roadmap item A7).

### 4.5 Device management deferred (decisions O-7, P-4) — compensating controls
MDM is **not** bought yet (doc 07 P-4), so remote wipe, kiosk lock-down and managed app distribution are not available in the first pilot step. Until MDM is decided: (1) devices in the pilot are the **small test set** only and carry **no real stock data** until the encrypted queue (A7) exists; (2) signed builds are installed by IT by hand (sideload or internal link), with a list of enrolled devices kept by a named person; (3) loss of a device = deactivate the staff profile and disable the Supabase user, which revokes server access immediately (queued commands on the device are then rejected with 401/`PERMISSION_REVOKED`); (4) app lock/PIN and OS disk encryption are mandatory; (5) Station mode kiosk lock-down is done by OS kiosk settings on test tablets. **Decision 2026-12-12:** MDM **vendor selection and procurement are deferred**. The requirements and options are **evaluated before final pilot acceptance** (doc 13 §8). **Hard stop:** the pilot does not extend beyond the test set, or handle real data on more than a handful of devices, until that evaluation is done and the outcome (an MDM or an equivalent managed process) is recorded.

### 4.6 External penetration test — preparation (decision O-7b)

**Timing.** Mandatory **before UAT**. Working back from the UAT start date: feature freeze and release candidate on staging → external test (5–10 working days for this scope, estimate to be confirmed by the supplier) → report (about 5 working days) → fixes (2–3 weeks, depending on findings) → retest (2–3 days) → UAT start. **Book the supplier at least 6 weeks before the planned test start; request quotes 8–10 weeks before.** If the date slips, UAT slips with it; it is not skipped or moved after UAT.

**Scope (in).** PMS API (every endpoint in the OpenAPI), `pms-web` and Station mode, `pms-mobile` (Android build, local storage, offline queue, token handling; iOS if shipped), Supabase Auth configuration as used by PMS (token validation, `principal_type`, audience), authorization (cross-factory, **cross-legal-entity**, privilege escalation, approver-equals-requester, `Idempotency-Key` abuse), attachment handling and signed URLs, the dormant integration endpoints (verify they are off by default), staging infrastructure configuration (TLS, headers, CORS, exposed ports), and a review of CI/CD secret handling. **Out:** SMS systems, physical and social-engineering tests, denial-of-service load beyond agreed rate checks, production.

**Approach.** Grey-box: documentation and OpenAPI supplied, at least 6 test accounts across roles, **2 factories and 2 legal entities** of synthetic data, optional source access. Reference methods: OWASP ASVS level 2, OWASP API Security Top 10, OWASP MASVS for the mobile app.

**Entry criteria (all required):** release candidate frozen and deployed to staging; internal validation C3a done and the RLS spike result recorded; synthetic data and accounts prepared; monitoring on so the team can observe the test; named technical contact and an agreed stop procedure; signed rules of engagement and NDA.

**Rules of engagement.** Staging only; no production data; agreed time window and source IP addresses; stop and call on any finding that could affect other systems; daily status note; no data leaves the supplier's controlled environment.

**Deliverables.** Report with severity per finding (CVSS), reproduction steps and remediation advice, executive summary, **one retest included**, and an attestation letter at the end. Findings are tracked as defects with owners and dates. **Exit criteria:** zero open high or critical findings; medium findings have an owner and a date; the report is archived and referenced in the go/no-go.

**Supplier options (categories and selection criteria; no supplier is named or chosen).**

| Option | Strengths | Watch-outs |
|---|---|---|
| Local accredited security consultancy | Local language, faster scheduling, easier contracting | Check depth in API and Flutter/Android testing |
| International specialist firm | Strong API and mobile specialisation, mature reporting | Higher cost, longer lead time, data-handling terms |
| The group's own security team, **if independent of the PMS developers** | Context, no external contract | Must not be the build team; may not satisfy an "independent" requirement; check capacity |
| Crowd or bug-bounty platform | Many testers, low entry cost | **Supplementary only**: no scope control, no attestation; never the mandatory test |

Selection criteria: independence from the developers; references for API plus Android/Flutter work; recognised certifications (for example ISO 27001 for the firm, recognised tester certifications for individuals); data-handling and NDA terms; **retest included**; report quality (sample requested); availability inside the window; price against a written scope. **Action now:** take the supplier shortlist from the company's approved vendor list through procurement, using this scope as the request for quotation. Cost cannot be estimated here; quotations decide it.

## 5. Observability
Structured JSON logs with `correlationId`, `userId` (id only), `operation`; metrics: request latency, posting latency, idempotent replays, outbox backlog and `DEAD` count, queue age on mobile (reported by sync), reconcile mismatch count; alerts: error rate, p95 above target, outbox `DEAD > 0`, backup failure, disk, reconcile mismatch > 0. Health endpoints for readiness and liveness. Tooling choice is a deployment decision.
