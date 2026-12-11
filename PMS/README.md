# PMS — Production Management System

Standalone production management system (own backend, own database). **Not started yet** — see `docs/architecture/` for the approved architecture and roadmap.

Planned layout (created when Phase 1 starts):

```
PMS/
├─ pms-backend/     Spring Boot modular monolith
├─ pms-web/         Production Web (React)
├─ pms-mobile/      Production Mobile (Flutter)
└─ docker-compose.yml   own Postgres + backend + web (never shares a database with SMS)
```

PMS must not depend on SMS code, database or services. Optional integration is introduced in roadmap Phase 6 through `../contracts/`.
