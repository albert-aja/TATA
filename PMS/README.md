# PMS — Production Management System

Standalone production management system (own backend, own database). Implemented on `main`: `pms-backend`, `pms-web`, and `pms-mobile` for Phase 1 (identity, scope, org/staff, numbering, dormant outbox/inbox), 2a (item master), 2b (inventory core), 2c-1 (suppliers, purchase orders, goods receipts), 2c-2 (pallets, putaway, labels), Phase 3a–3e (BOMs, routings, work orders, work-order execution, FEFO reservations, expiry/quarantine issue guards, `serial_policy` output serials & full trace, mobile WO/trace/downtime/station/notifications, shifts & downtime data, Station mode, scheduled reorder/expiry jobs, factory-scoped in-app notifications; `V10`–`V17`), Phase 4a–4e (Quality Core, NCR/Rework/Supplier Returns/Recall, Mobile QC, Costing Foundation, and Actual Production Costing & Variance; `V18`–`V21`), and **Phase 5a–5d (Dispatch, Planning, Reporting & Pilot Hardening, `V22`–`V25`)**: Shipments & `IN_TRANSIT_OUT` (`5a`), Production Plans, BOM Readiness & Workstation Schedule (`5b`), Operational Reports, OEE-lite & CSV Exports (`5c`), and Pilot Hardening (`5d`: CORS `Idempotency-Key`/`X-Correlation-Id`, security headers, `CorrelationIdFilter`, graceful shutdown + readiness/liveness probes, `OPS_VIEW` + `/api/v1/ops/health-summary` + `/admin/ops`, Docker persistence/healthchecks, `PMS/ops/` backup/restore-drill/smoke/k6 scripts, `docs/runbooks/*`). Verified: backend 109 unit/ArchUnit/ownership tests pass + 277 main / 110 test compile, web 65 files / 283 tests + lint + build clean, mobile `flutter analyze` 0 issues / `flutter test` 54/54 pass; Testcontainers `*IT` compiled and await Docker Desktop; `pms-mobile` not yet run on a physical device. Not started: 2c-3 (transfers, counts), 2d-flows (receive, putaway, transfer, count, label print on mobile), CI (A6), and Phase 6 (optional SMS integration). See `docs/architecture/` (the roadmap of record is `14-revised-roadmap.md`, status section 2).

Run everything: `docker compose up -d --build` (set the Supabase values in `.env`, copied from `.env.example`) — or only the database with `docker compose up -d pms-postgres` and run the apps from their folders. Layout:

```
PMS/
├─ pms-backend/     Spring Boot modular monolith
├─ pms-web/         Production Web (React)
├─ pms-mobile/      Production Mobile (Flutter)
└─ docker-compose.yml   own Postgres + backend + web (never shares a database with SMS)
```

PMS must not depend on SMS code, database or services. Optional integration is introduced in roadmap Phase 6 through `../contracts/`.
