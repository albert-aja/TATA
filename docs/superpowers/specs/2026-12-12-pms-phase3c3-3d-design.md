# PMS Phase 3c-3 & 3d — Reservations, Expiry/Quarantine Guards, Serial Policy, Trace & Mobile WO Execution (design)

Date: 2026-12-12 · Status: Approved plan · Branches: `feat/pms-phase3c3-reservations` (stacked on `main`), `feat/pms-phase3d-mobile-wo` (stacked on 3c-3). Source: `docs/architecture/04-pms-database-design.md` §6, §8, `docs/architecture/08-platform-standards.md` §2, `docs/architecture/10-operational-capabilities.md` §2.3, `docs/architecture/14-revised-roadmap.md`.

## Intent
Finish PMS Phase 3 production execution in two slices:
1. **Slice 3c-3 (backend & web):** material reservations with FEFO allocation and exclusive available stock, expiry & quarantine posting guards (risk F-6), output `serial_policy` assignment and production lot origin, forward/backward trace across lots, serials, and pallets, plus explicit `start` and `defects` endpoints and doc 08 §2 compliance (machine error codes, `X-Total-Count` pagination).
2. **Slice 3d (`pms-mobile`):** work order lookup & scan, start & complete, consume/output/scrap/defects, and genealogy trace view — all writes queued offline with `command_id` = `Idempotency-Key`.

## Out of scope (remains "Not found in code" in doc 14)
Shift calendar, downtime events, Station mode, scheduled expiry/reorder jobs, and notifications.

## Design Decisions (3c-3)
- **Migration `V14__wo_reservations_serials_guards.sql`:**
  - `inv.stock_balance`: enforce `qty_reserved <= qty_on_hand` (`ck_stock_balance_reserved_le_on_hand`).
  - `inv.reservation`: polymorphic source (`source_doc_type`, `source_doc_id`, `source_line_id`), location (`factory_id`, `warehouse_id`, `bin_id`/`bin_key`, `item_id`, `lot_id`/`lot_key`, `inventory_class`), `qty_reserved`, `qty_fulfilled`, `status` (`ACTIVE|PARTIAL|CONSUMED|RELEASED`), `expires_at`, `released_at`, `release_reason`.
  - `wo.wo_material_requirement.reserved_qty`, `wo.serial_counter`, append-only `wo.wo_defect` (with trigger).
  - Permissions: `WO_RESERVE` (factory scope; `SUPER_ADMIN`, `FACTORY_MANAGER`) and `INV_EXPIRED_OVERRIDE` (warehouse/factory scope; `SUPER_ADMIN` only).
- **Reservations:**
  - `POST /work-orders/{id}/release` reserves available RAW/PACKAGING stock by default (`?reserve=true`, optional `?warehouseId=`) using FEFO (`expires_at asc nulls last`, `manufactured_at asc nulls last`). Shortages are returned/tolerated without blocking release.
  - `POST /work-orders/{id}/reservations` reserves on demand (auto-FEFO or explicit lines); `POST /work-orders/{id}/reservations/release` releases manually; `GET /work-orders/{id}/reservations` and `GET /api/v1/reservations` are paginated (`page`, `size`, `X-Total-Count`).
  - Issuing consumes matching reservations first and trims excess requirement reservations if an alternate lot was issued.
  - Cancelling or completing a work order automatically releases any remaining active reservations in the same transaction.
  - `InventoryPostingService` OUT movements enforce `(qty_on_hand - qty_reserved) >= qty` (`422 INSUFFICIENT_STOCK`). `GET /api/v1/stock` returns `qtyReserved` and `qtyAvailable`.
- **Expiry & quarantine guard (F-6):**
  - Operational OUT movements (`ISSUE_TO_WO`, `CONSUME`, `TRANSFER_OUT`, `DISPATCH_OUT`) block `QUARANTINE` (`422 LOT_QUARANTINED`), `REJECTED` (`422 LOT_REJECTED`), and `EXPIRED` or `expires_at <= now` (`422 LOT_EXPIRED`).
  - `LOT_EXPIRED` can be overridden only with non-blank `expiredOverrideReason` and `INV_EXPIRED_OVERRIDE` at that scope (audited as `LOT_EXPIRED_OVERRIDE`); `LOT_QUARANTINED` and `LOT_REJECTED` are never overrideable. Write-offs (`ADJUST_OUT`, `SCRAP`, reversals) remain allowed.
- **Serial policy & production lots:**
  - `ItemInfo` exposes `lotPolicy` and `serialPolicy`.
  - `OUTPUT` creates new lots with `origin = 'PRODUCTION'` (defaulting `manufacturedAt = now` and `expiresAt = now + shelfLifeDays` when omitted and shelf life is configured).
  - `serialPolicy`: respects `assignAt` (`OUTPUT` default, `PACK`, `DISPATCH`). When `assignAt = OUTPUT` and `mode = AUTO` (or `autoGenerate = true`) and caller omits serials, `WorkOrderExecutionService` allocates sequential serials from `wo.serial_counter` (`{prefix}{separator}{zero-padded seq}`). Passing serials when `assignAt != OUTPUT` fails with `422 SERIAL_POLICY_VIOLATION`.
- **Trace & mobile execution parity:**
  - `InventoryTraceQuery` exposes read-only lot/serial/pallet lookups to `wo` while preserving module boundaries (`InventoryOwnershipTest`, `StandaloneArchitectureTest`).
  - `GET /work-orders/trace` accepts `lotId`, `lotNo`, `serialNo`, or `palletCode`, returns forward & backward trace including serials and pallets, and paginates with `X-Total-Count`.
  - `POST /work-orders/{id}/start` (`WO_EXECUTE`, optional `Idempotency-Key`), `POST /work-orders/{id}/complete` (optional `Idempotency-Key`), `POST/GET /work-orders/{id}/defects` (`WO_EXECUTE`/`WO_VIEW`, mandatory `Idempotency-Key` on POST, paginated GET).
- **Platform `ApiError` & Pagination (doc 08 §2):**
  - `ApiError` adds `code`, `retryable`, and optional `details`.

## Design Decisions (3d — `pms-mobile`)
- `BusinessError` parses `code` from server `ApiError`.
- Offline `CommandQueue` adds `wo.start`, `wo.complete`, `wo.consume`, `wo.scrap`, `wo.output`, `wo.defect`; every write reuses `commandId` as `Idempotency-Key` across retries.
- New screens under `lib/features/work_orders/` and `lib/features/trace/` gated by `WO_VIEW` and `WO_EXECUTE`: WO lookup/scan, WO detail, consume/scrap, output, defect, and genealogy trace (by lot/serial/pallet).
