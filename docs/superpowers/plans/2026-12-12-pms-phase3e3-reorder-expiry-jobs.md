# PMS Phase 3e-3 — Reorder & Expiry Scheduled Jobs (plan)

Design: `docs/superpowers/specs/2026-12-12-pms-phase3e-remaining-design.md`. Branch: `feat/pms-phase3e3-reorder-expiry-jobs` (stacked on `feat/pms-phase3e2-station-mode`). Flyway `V16`.

- [ ] Task 1: `V16__reorder_expiry_jobs.sql` (`inv.replenishment_signal`, `platform.job_run_log`) + update `InventoryOwnershipTest.java` regex.
- [ ] Task 2: Add `com.pms.platform.events` domain event records, `com.pms.platform.jobs` (`JobSchedulingConfig`, `JobLockHelper`, `JobRunLogger`), and `ItemQuery.activeReorderTargets()`.
- [ ] Task 3: Write TDD `ScheduledJobsIT.java` and expand `InventoryIsolationIT.java` (expiry job transitions + `LOT_EXPIRED` audit + guard consistency, reorder signal creation/resolution/pagination, multi-instance advisory lock concurrency, scope matrix on `/api/v1/replenishment-signals`).
- [ ] Task 4: Implement `ExpiryJobService`, `ReorderJobService`, and `ReplenishmentController` in `com.pms.inventory`.
- [ ] Task 5: Run backend (`*Test`) suite; commit branch.
