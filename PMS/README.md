# PMS — Production Management System

Standalone production management system (own backend, own database). Implemented on `main`: `pms-backend`, `pms-web`, and `pms-mobile` for Phase 1 (identity, scope, org/staff, numbering, dormant outbox/inbox), 2a (item master), 2b (inventory core), 2c-1 (suppliers, purchase orders, goods receipts), 2c-2 (pallets, putaway, labels), Phase 3a–3e (BOMs, routings, work orders, work-order execution, FEFO reservations, expiry/quarantine issue guards, `serial_policy` output serials & full trace, mobile WO/trace/downtime/station/notifications, shifts & downtime data, Station mode, scheduled reorder/expiry jobs, factory-scoped in-app notifications; `V10`–`V17`), **Phase 4a–4e (Quality & Costing, `V18`–`V21`)**: Quality Core (`defect_code`, `inspection_plan`, `inspection`, `AttachmentStore`, incoming GRN quarantine, QC lot release/reject), NCR/Rework/Supplier Returns/Recall, Mobile QC (`/qc/inspections` & offline queue), Costing Foundation (removes `item.standard_cost`, adds `item.cost_granularity`, rates, overhead pools/rules, standard cost roll-up & outbox), and Actual Production Costing & Variance (`cost.cost_ledger`, `cost.production_cost` `PROVISIONAL → FINAL → SUPERSEDED` in `LOT`/`UNIT` scopes, completeness + `COST_OVERRIDE` waivers, maker-checker `cost.cost_adjustment`, 7-type `cost.production_variance`, `pms.cost.production_finalized`/`correction_published` outbox, and web production cost/variance pages; verified backend 95 unit/ArchUnit tests + 250 main / 97 test compile, web 61 files / 270 tests + lint + build clean, mobile `flutter analyze` 0 issues / `flutter test` 54/54 pass; Testcontainers `*IT` compiled and await Docker Desktop; `pms-mobile` not yet run on a physical device). Not started: 2c-3 (transfers, counts), 2d-flows (receive, putaway, transfer, count, label print on mobile), CI (A6), and Phases 5–6. See `docs/architecture/` (the roadmap of record is `14-revised-roadmap.md`, status section 2).

Run everything: `docker compose up -d --build` (set the Supabase values in `.env`, copied from `.env.example`) — or only the database with `docker compose up -d pms-postgres` and run the apps from their folders. Layout:

```
PMS/
├─ pms-backend/     Spring Boot modular monolith
├─ pms-web/         Production Web (React)
├─ pms-mobile/      Production Mobile (Flutter)
└─ docker-compose.yml   own Postgres + backend + web (never shares a database with SMS)
```

PMS must not depend on SMS code, database or services. Optional integration is introduced in roadmap Phase 6 through `../contracts/`.
