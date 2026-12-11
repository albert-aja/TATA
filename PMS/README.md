# PMS — Production Management System

Standalone production management system (own backend, own database). **Phase 1 is complete**: `pms-backend` (identity, scope, org/staff APIs, numbering, dormant outbox/inbox) and `pms-web` (login, shell, admin pages). **Phase 2a (item master) is complete**; Phases 2b–2d (inventory core, procurement/receiving/transfers/counts, Flutter mobile) and later phases are not started — see `docs/architecture/` for the approved architecture and roadmap.

Run everything: `docker compose up -d --build` (set the Supabase values in `.env`, copied from `.env.example`) — or only the database with `docker compose up -d pms-postgres` and run the apps from their folders. Layout:

```
PMS/
├─ pms-backend/     Spring Boot modular monolith
├─ pms-web/         Production Web (React)
├─ pms-mobile/      Production Mobile (Flutter)
└─ docker-compose.yml   own Postgres + backend + web (never shares a database with SMS)
```

PMS must not depend on SMS code, database or services. Optional integration is introduced in roadmap Phase 6 through `../contracts/`.
