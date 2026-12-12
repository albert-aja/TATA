# PMS Phase 3e-1 — Shift & Downtime Data (plan)

Design: `docs/superpowers/specs/2026-12-12-pms-phase3e-remaining-design.md`. Branch: `feat/pms-phase3e1-shift-downtime` (stacked on `feat/pms-phase3d-mobile-wo`). Flyway `V15`.

- [x] Task 1: `V15__shift_downtime.sql` (`org.shift`, `org.shift_calendar`, `org.workstation_shift`, `rtg.routing_operation.ideal_cycle_seconds`, `wo.downtime_category` + seeds, `wo.downtime_event`, permissions `SHIFT_VIEW`, `SHIFT_MANAGE`, `DOWNTIME_VIEW`, `DOWNTIME_RECORD`, `DOWNTIME_MANAGE`) + update `WorkOrderOwnershipTest.java` regex.
- [x] Task 2: Write TDD integration & unit tests `ShiftApiIT.java` and `DowntimeApiIT.java` (including full scope matrices across factories and roles).
- [x] Task 3: Implement `ShiftDtos`, `ShiftService`, `ShiftController` in `com.pms.org` (using `JdbcTemplate` and `OrgScopeCatalog`) and `DowntimeDtos`, `DowntimeService`, `DowntimeController` in `com.pms.wo` (using `WorkstationDirectory` and `Idempotency.lock`), plus optional `idealCycleSeconds` support in routing operation create/read.
- [x] Task 4: `pms-web` — TDD tests + `ShiftsPage.tsx`, `DowntimePage.tsx`, `App.tsx` routes, and `navigation.ts` entries.
- [x] Task 5: `pms-mobile` — TDD tests + `WorkstationRow`, `DowntimeCategory`, `DowntimeEvent` models, `PmsApi` shift/downtime endpoints, `downtime.start` / `downtime.stop` queue handlers in `providers.dart` & `queue_screen.dart`, `DowntimeScreen` + `/downtime` route + `HomeScreen` tile.
- [x] Task 6: Run backend (`*Test`), web (`test`, `lint`, `build`), and mobile (`analyze`, `test`) suites; commit branch.
