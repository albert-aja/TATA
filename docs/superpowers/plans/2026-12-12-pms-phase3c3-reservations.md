# PMS Phase 3c-3 — Reservations, Expiry/Quarantine Guard, Serial Policy & Trace (plan)

Design: `docs/superpowers/specs/2026-12-12-pms-phase3c3-3d-design.md`. Branch: `feat/pms-phase3c3-reservations` (off `main`). Flyway `V14`.

- [ ] Task 1: Platform `ApiError` (`code`, `retryable`, `details`) + `GlobalExceptionHandlerTest`.
- [ ] Task 2: `V14__wo_reservations_serials_guards.sql` + `WorkOrderSchemaIT` + `InventoryOwnershipTest` / `WorkOrderOwnershipTest` / `StandaloneArchitectureTest`.
- [ ] Task 3: Expose `lotPolicy`/`serialPolicy` on `ItemInfo`; implement expiry/quarantine guard, available-stock check (`qty_on_hand - qty_reserved`), production lot origin, and `serial_policy` output deferral in `InventoryPostingService` (`PostingGuardsIT`).
- [ ] Task 4: `ReservationService`, `StockQueryService` (`qtyReserved`/`qtyAvailable`, paginated `GET /api/v1/reservations`), `InventoryTraceQuery` (`InventoryIsolationIT`).
- [ ] Task 5: `WorkOrderService` & `WorkOrderExecutionService` (auto/on-demand/manual-release reservations, cancel/complete release, auto serial assignment at output, `start`, `defects`, idempotent `complete`, serial/lot/pallet genealogy & trace, pagination `X-Total-Count`, `WorkOrderPhase3c3IT` + scope matrix).
- [ ] Task 6: `pms-web` (`StockPage` reserved/available, `WorkOrderDetailPage` reservations/start/defects/trace/genealogy serials & pallets, `ExecutionDialog`, `OutputDialog`, `DefectDialog`, tests + lint + build).
- [ ] Task 7: Docs (`04`, `05`, `14`, READMEs) after all tests pass.
