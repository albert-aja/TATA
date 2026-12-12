# PMS — Production Management System

Standalone production management system (own backend, own database). Implemented on `main`: `pms-backend` and `pms-web` for Phase 1 (identity, scope, org/staff, numbering, dormant outbox/inbox), 2a (item master), 2b (inventory core), 2c-1 (suppliers, purchase orders, goods receipts), 2c-2 (pallets, putaway, labels) and Phase 3a–3c-2 (BOMs, routings, work orders, work-order execution). Completed on stacked Phase 3 branches (`feat/pms-phase3c3-reservations` .. `feat/pms-phase3e4-notifications`, awaiting merge to `main`): reservations & expiry/quarantine issue guards, `serial_policy` output serials & full trace, mobile work-order execution/trace/downtime/station/notifications, shifts & downtime data, Station mode (mobile + web `/station` kiosk), scheduled reorder/expiry jobs, and factory-scoped in-app notifications (`V14`–`V17`; verified 444 backend tests, 249 web tests, 49 mobile tests; `pms-mobile` not yet run on a physical device). Not started: 2c-3 (transfers, counts), 2d-flows (receive, putaway, transfer, count, label print on mobile), CI (A6), and Phases 4 and later. See `docs/architecture/` (the roadmap of record is `14-revised-roadmap.md`, status section 2).

Run everything: `docker compose up -d --build` (set the Supabase values in `.env`, copied from `.env.example`) — or only the database with `docker compose up -d pms-postgres` and run the apps from their folders. Layout:

```
PMS/
├─ pms-backend/     Spring Boot modular monolith
├─ pms-web/         Production Web (React)
├─ pms-mobile/      Production Mobile (Flutter)
└─ docker-compose.yml   own Postgres + backend + web (never shares a database with SMS)
```

PMS must not depend on SMS code, database or services. Optional integration is introduced in roadmap Phase 6 through `../contracts/`.
