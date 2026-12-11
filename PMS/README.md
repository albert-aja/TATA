# PMS — Production Management System

Standalone production management system (own backend, own database). **Phase 1 / slice 1 done in `pms-backend`** (identity, scope, org and staff APIs; see its README). Everything else is not started — see `docs/architecture/` for the approved architecture and roadmap.

Layout:

```
PMS/
├─ pms-backend/     Spring Boot modular monolith
├─ pms-web/         Production Web (React)
├─ pms-mobile/      Production Mobile (Flutter)
└─ docker-compose.yml   own Postgres + backend + web (never shares a database with SMS)
```

PMS must not depend on SMS code, database or services. Optional integration is introduced in roadmap Phase 6 through `../contracts/`.
