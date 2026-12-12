# PMS Phase 3d — `pms-mobile` Work Order Execution & Trace (plan)

Design: `docs/superpowers/specs/2026-12-12-pms-phase3c3-3d-design.md`. Branch: `feat/pms-phase3d-mobile-wo` (stacked on `feat/pms-phase3c3-reservations`).

- [ ] Task 1: `ApiError` (`code`), `models.dart` (WO, requirements, operations, genealogy, trace, defects, `StockRow` reserved/available), `PmsApi` WO & trace endpoints (`Idempotency-Key` on all writes), `CommandQueue` WO command dispatch & retry-key reuse tests (`pms_api_test.dart`, `command_queue_test.dart`).
- [ ] Task 2: `WorkOrderLookupScreen` (search, status filter, barcode/QR scan) & `WorkOrderDetailScreen` (requirements, operations, genealogy, defects, `WO_EXECUTE`-gated `Start` & `Complete`).
- [ ] Task 3: `WoConsumeScrapScreen`, `WoOutputScreen`, `WoDefectScreen` (all writes routed through offline `CommandQueue` with `command_id` = `Idempotency-Key`).
- [ ] Task 4: `TraceScreen` (forward/backward trace by Lot, Serial, or Pallet with scan), `HomeScreen` & `router.dart` (`WO_VIEW` gating), `StockLookupScreen` available qty, widget tests (`work_orders_test.dart`, `trace_screen_test.dart`).
- [ ] Task 5: `flutter analyze` & `flutter test` green, docs (`05`, `14`, `PMS/README.md`, `PMS/pms-mobile/README.md`), full suite re-verification.
