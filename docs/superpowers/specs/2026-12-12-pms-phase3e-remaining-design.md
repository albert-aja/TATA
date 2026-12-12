# PMS Phase 3e — Shift & Downtime, Station Mode, Reorder/Expiry Jobs & Notifications (design)

Date: 2026-12-12 · Status: Approved plan · Stacked branches off `feat/pms-phase3d-mobile-wo`:
1. `feat/pms-phase3e1-shift-downtime` (Flyway `V15`)
2. `feat/pms-phase3e2-station-mode`
3. `feat/pms-phase3e3-reorder-expiry-jobs` (Flyway `V16`)
4. `feat/pms-phase3e4-notifications` (Flyway `V17`)

Source: `docs/architecture/04-pms-database-design.md`, `docs/architecture/08-platform-standards.md` §1–2, `docs/architecture/10-operational-capabilities.md` §1, §2.3, §4.3, §5 (ADR-022), `docs/architecture/11-non-functional-and-security.md`, `docs/architecture/14-revised-roadmap.md` (§2, B7).

## Intent
Complete all remaining Phase 3 operational capabilities across backend, `pms-web`, and `pms-mobile` in four independently testable slices while preserving module boundaries (`StandaloneArchitectureTest`, `*OwnershipTest`), doc 08 API contracts (`page`/`size` + `X-Total-Count`, `ApiError` machine `code`, `Idempotency-Key` on writes), and zero cross-system coupling with `SMS/*`.

## Out of scope
- Phase 4 (quality, costing), CI setup (roadmap A6), email or push delivery (Phase 6 outbox remains untouched for Phase 3e notifications), and OEE calculations/reporting (schema stores the raw shift, cycle-time, and downtime data needed later).

## Slice 3e-1 — Shift & Downtime (`feat/pms-phase3e1-shift-downtime`, `V15`)
- **Database (`V15__shift_downtime.sql`):**
  - `org.shift` (per-factory definitions: `code`, `name`, `start_time`, `end_time`, `break_minutes`, `crosses_midnight`, `active`).
  - `org.shift_calendar` (factory/date/shift overrides and planned/unplanned holiday flags).
  - `org.workstation_shift` (workstation-to-shift effective assignments).
  - `rtg.routing_operation.ideal_cycle_seconds` (nullable `numeric(12,3)` for future OEE-lite availability/performance).
  - `wo.downtime_category` (managed list of reason codes: `MECH`, `ELEC`, `MATL`, `CHGO`, `QUAL`, `OPR`, `OTHER`, plus factory/org CRUD).
  - `wo.downtime_event` (against `workstation_id`, optional `wo_id`, `category_code`, `reason`, `started_at`, `ended_at`, computed/persisted `duration_seconds`, `recorded_by`, `stopped_by`, partial unique index enforcing at most 1 open downtime per workstation).
  - Permissions: `SHIFT_VIEW`, `SHIFT_MANAGE`, `DOWNTIME_VIEW`, `DOWNTIME_RECORD`, `DOWNTIME_MANAGE`.
- **Backend:**
  - `ShiftDtos`/`ShiftService`/`ShiftController` in `com.pms.org` (using `JdbcTemplate` per `orgRepositoriesAreOnlyUsedByOrgService`).
  - `DowntimeDtos`/`DowntimeService`/`DowntimeController` in `com.pms.wo` using `WorkstationDirectory` and `Idempotency.lock` for `POST /api/v1/downtime-events/start` and `POST /api/v1/downtime-events/{id}/stop`.
- **Web (`pms-web`) & Mobile (`pms-mobile`):**
  - Web: `ShiftsPage.tsx`, `DowntimePage.tsx`, nav & routes under `SHIFT_VIEW` / `DOWNTIME_VIEW`.
  - Mobile: `WorkstationRow`/`DowntimeCategory`/`DowntimeEvent`, `downtime.start` & `downtime.stop` in offline `CommandQueue`, `DowntimeScreen` at `/downtime`.

## Slice 3e-2 — Station Mode (`feat/pms-phase3e2-station-mode`)
- **Backend:** `GET /api/v1/workstations/{workstationId}/station` (`StationController`/`StationService` in `com.pms.wo`) returning active/released work orders targeting that workstation, current active shift info, active downtime event if any, recent output/scrap/defect summary, and available downtime categories (`WO_VIEW` + `DOWNTIME_VIEW` scope checked).
- **Mobile (`pms-mobile`):** Large-touch `StationScreen` at `/station` locked to a chosen workstation: current WO card, Start/Complete, quick Output/Scrap, Start/Stop Downtime button, queue status banner — all writes routed through `CommandQueue` with `commandId` as `Idempotency-Key`.
- **Web kiosk (`pms-web`):** Standalone kiosk route `/station` outside `AppLayout` (per doc 10 §5 ADR-022) with workstation picker, fullscreen-friendly large buttons, `Idempotency-Key` per action, and explicit offline guard notice when disconnected.

## Slice 3e-3 — Reorder & Expiry Jobs (`feat/pms-phase3e3-reorder-expiry-jobs`, `V16`)
- **Database (`V16__reorder_expiry_jobs.sql`):**
  - `inv.replenishment_signal` (`factory_id`, `item_id`, `on_hand_qty`, `reserved_qty`, `available_qty`, `reorder_point`, `suggested_qty`, `status` `OPEN|ACKNOWLEDGED|RESOLVED`, partial unique open signal per `(factory_id, item_id)`).
  - `platform.job_run_log` (`job_name`, `instance_id`, `started_at`, `finished_at`, `status`, `items_processed`, `error_message`).
- **Platform:** `com.pms.platform.jobs` (`JobSchedulingConfig` gated by `pms.jobs.enabled=true`, `JobLockHelper` using `pg_try_advisory_lock`, `JobRunLogger` with `Propagation.REQUIRES_NEW`) and `com.pms.platform.events` domain event records.
- **Inventory Jobs (`com.pms.inventory`):**
  - `ExpiryJobService`: finds lots with `expires_at <= now` and transitions eligible statuses (`RELEASED`/`AVAILABLE` -> `EXPIRED`, consistent with `InventoryPostingService` guard) + writes `inv.lot_status_audit` (`LOT_EXPIRED`), emits `LotExpiredEvent`, and evaluates lots expiring within configurable warning window (`LotExpiringEvent`).
  - `ReorderJobService`: queries `ItemQuery.activeReorderTargets()`, aggregates available stock (`qty_on_hand - qty_reserved`), opens/updates/resolves `inv.replenishment_signal`, emits `LowStockDetectedEvent`.
  - `ReplenishmentController`: paginated `GET /api/v1/replenishment-signals` (`INV_VIEW`) and `POST /api/v1/replenishment-signals/{id}/acknowledge` (`INV_ADJUST` or `PO_MANAGE`).

## Slice 3e-4 — Notifications (`feat/pms-phase3e4-notifications`, `V17`)
- **Database (`V17__notifications.sql`):** `notif.notification` (`recipient_id`, `factory_id`, `type`, `title`, `body`, `entity_type`, `entity_id`, `dedup_key`, `read_at`, `created_at` with partial unique unread `dedup_key` index), permission `NOTIF_VIEW`.
- **Platform & Producers:** `RecipientDirectory` in `com.pms.platform.scope` implemented by `IamRecipientDirectory` in `com.pms.iam`; domain `ApplicationEvent`s published by `WorkOrderService.hold`, `AdjustmentService.submit`, `PurchaseOrderService.submit`, `BomService.submit`, `RoutingService.submit`, plus Slice 3e-3 job events.
- **Notification Module (`com.pms.notification`):** `NotificationService`, `NotificationEventListener`, `NotificationController` (`GET /api/v1/notifications`, `GET /api/v1/notifications/unread-count`, `POST /api/v1/notifications/{id}/read`, `POST /api/v1/notifications/read-all`), `X-Total-Count` pagination, factory scope check, strict 404 on cross-user access.
- **Web & Mobile:** Web header bell badge + `/notifications` page (`NotificationsPage.tsx`); Mobile header bell + `NotificationsScreen` at `/notifications`.
