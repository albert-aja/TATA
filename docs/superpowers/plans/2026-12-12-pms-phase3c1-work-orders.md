# PMS Phase 3c-1 — Work orders core (plan)

Design: `docs/superpowers/specs/2026-12-12-pms-phase3c1-work-orders-design.md`. Branch `feat/pms-phase3c1-work-orders` (worktree `../SMS-3c`, stacked on `feat/pms-phase3b-routing`). Next Flyway version on this stack: `V11` (2c-2 plans `V9`; the later branch to merge renumbers).

- [ ] Task 1: `BomQuery` (bom) and `RoutingQuery` (routing) public APIs + tests.
- [ ] Task 2: `V12__work_orders.sql` + `WorkOrderSchemaIT`.
- [ ] Task 3: `com.pms.wo` service/controller/DTOs; `WorkOrderApiIT` (create, validation, edit draft, release snapshot + scaling, hold/resume, cancel, history, scope matrix, concurrency).
- [ ] Task 4: architecture rules (`WorkOrderOwnershipTest`, ArchUnit); full backend suite.
- [ ] Task 5: web `features/wo` (list, create dialog, detail), route `/work-orders`, nav entry; tests, lint, build.
- [ ] Task 6: docs (architecture §8 "Phase 3c-1 decisions", roadmap, READMEs).
