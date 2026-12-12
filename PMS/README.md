# PMS — Production Management System

Standalone production management system (own backend, own database). Implemented on `main`: `pms-backend` and `pms-web` for Phase 1 (identity, scope, org/staff, numbering, dormant outbox/inbox), 2a (item master), 2b (inventory core), 2c-1 (suppliers, purchase orders, goods receipts), 2c-2 (pallets, putaway, labels) and Phase 3a-3c-2 (BOMs, routings, work orders, work-order execution). `pms-mobile` (Flutter, Phase 2d shell: login, scan, stock lookup, offline queue) is implemented and unit-tested but has not been run on a device. Not started: 2c-3 (transfers, counts), 2d-flows (receive, putaway, transfer, count, label print on mobile), the rest of Phase 3, and Phases 4 and later. See `docs/architecture/` (the roadmap of record is `14-revised-roadmap.md`, status section 2).

Run everything: `docker compose up -d --build` (set the Supabase values in `.env`, copied from `.env.example`) — or only the database with `docker compose up -d pms-postgres` and run the apps from their folders. Layout:

```
PMS/
├─ pms-backend/     Spring Boot modular monolith
├─ pms-web/         Production Web (React)
├─ pms-mobile/      Production Mobile (Flutter)
└─ docker-compose.yml   own Postgres + backend + web (never shares a database with SMS)
```

PMS must not depend on SMS code, database or services. Optional integration is introduced in roadmap Phase 6 through `../contracts/`.
