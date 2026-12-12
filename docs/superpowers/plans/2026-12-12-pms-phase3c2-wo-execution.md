# PMS Phase 3c-2 — Work order execution (plan)

Design: `docs/superpowers/specs/2026-12-12-pms-phase3c2-wo-execution-design.md`. Branch `feat/pms-phase3c2-wo-execution` (worktree `../SMS-3c`, stacked on `feat/pms-phase3c1-work-orders`). Flyway `V12`.

- [ ] Task 1: `V12__work_order_execution.sql` + `PostingResult.lotId`; `WorkOrderExecutionSchemaIT`.
- [ ] Task 2: issue/return (+ `WorkOrderExecutionIT` happy path, limits, lots/serials, idempotency, atomicity, concurrency).
- [ ] Task 3: consume/scrap/output/complete.
- [ ] Task 4: genealogy + lot trace; reconciliation tie-out (ledger = movements), isolation matrix, architecture rules.
- [ ] Task 5: web execution panel, dialogs, movements, genealogy.
- [ ] Task 6: docs (architecture §8, roadmap, READMEs).
