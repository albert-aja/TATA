# PMS Phase 3e-2 — Station Mode (plan)

Design: `docs/superpowers/specs/2026-12-12-pms-phase3e-remaining-design.md`. Branch: `feat/pms-phase3e2-station-mode` (stacked on `feat/pms-phase3e1-shift-downtime`).

- [x] Task 1: Write TDD `StationApiIT.java` (workstation station summary payload, active WO/shift/downtime, scope matrix across factory boundaries and roles).
- [x] Task 2: Implement `StationDtos`, `StationService`, `StationController` (`GET /api/v1/workstations/{workstationId}/station`) in `com.pms.wo`.
- [x] Task 3: `pms-mobile` — TDD `test/station_mode_test.dart`, implement `StationView` model + `PmsApi.stationView`, large-touch `lib/features/station/station_screen.dart` (WO start/complete, output, scrap, downtime start/stop via offline `CommandQueue` with `Idempotency-Key`), `/station` route + `HomeScreen` card.
- [x] Task 4: `pms-web` — TDD `StationPage.test.tsx`, implement kiosk `src/features/station/StationPage.tsx` mounted at `/station` outside `AppLayout` (per ADR-022) with offline guard + `Idempotency-Key`, plus nav entry.
- [x] Task 5: Run backend (`*Test`), web (`test`, `lint`, `build`), and mobile (`analyze`, `test`) suites; commit branch.
