# PMS Phase 3b — Routing (plan)

Design: `docs/superpowers/specs/2026-12-12-pms-phase3b-routing-design.md`. Branch `feat/pms-phase3b-routing` (worktree `../SMS-3b`, stacked on `feat/pms-phase3a-bom`).

- [ ] Task 1: `V11__routing.sql` + `RoutingSchemaIT` (freeze triggers, one open/approved version, permissions, assignment uniqueness).
- [ ] Task 2: `WorkstationDirectory` (platform) implemented by org; `com.pms.routing` service/controller/DTOs; `RoutingApiIT` (create, validation, draft editing, approval, reject, retire, immutability, concurrency, assignments incl. scope/type/factory rules).
- [ ] Task 3: architecture rules (`RoutingOwnershipTest`, ArchUnit), full backend suite.
- [ ] Task 4: web `features/routing` (list, detail with assignments, editor), route `/routing`, nav entry; tests, lint, build.
- [ ] Task 5: docs (architecture §5, roadmap, READMEs).
