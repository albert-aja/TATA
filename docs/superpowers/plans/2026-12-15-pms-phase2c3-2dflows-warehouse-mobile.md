# PMS Phase 2c-3 & Phase 2d-flows: Transfers, Stock Counts & Warehouse Mobile Flows — Implementation Summary

> **Status:** Implemented on `main` (2026-12-15)  
> **Architecture references:** `docs/architecture/05-roadmap-and-base-code-plan.md` (Phase 2c-3 & 2d), `docs/architecture/08-platform-standards.md` (§1 Idempotency, §4 Offline conflict UX), `docs/architecture/14-revised-roadmap.md` (§4 B4b & B6)

---

## 1. Scope Implemented

### 1.1 Phase 2c-3 — Database Migration (`V27__transfers_and_stock_counts.sql`)
- **`inv.transfer` & `inv.transfer_line`:** Intra-factory bin/warehouse stock transfers (`DRAFT → POSTED | CANCELLED`, unique `command_id` & `post_command_id`, zero financial/valuation/tax columns per A5).
- **`inv.stock_count` & `inv.stock_count_line`:** Physical cycle/full/spot stock counts (`OPEN → SUBMITTED → POSTED | REJECTED | CANCELLED`, `system_qty`, `counted_qty`, `variance_qty`, unique `command_id` & `post_command_id`, zero pricing columns per A5).
- **RBAC (`iam.permission`):** Seeded `INV_TRANSFER`, `INV_COUNT`, and `INV_COUNT_APPROVE`, granted to `SUPER_ADMIN` and `FACTORY_MANAGER`.

### 1.2 Phase 2c-3 — Backend (`com.pms.inventory`) & Ownership
- **`TransferService`, `TransferController`, `TransferValidation`, `TransferDtos` (`/api/v1/transfers`):**
  - Enforces same-factory validation, warehouse-level `INV_TRANSFER` permission on both source and destination warehouses, bin ownership, and rejects identical source/destination moves.
  - Idempotent `POST /{id}/post` with mandatory `Idempotency-Key` header (`Idempotency.lock`), posting balanced `MovementKind.TRANSFER_OUT` / `MovementKind.TRANSFER_IN` ledger rows via `InventoryPostingService.post`.
- **`StockCountService`, `StockCountController`, `StockCountValidation`, `StockCountDtos` (`/api/v1/stock-counts`):**
  - Auto-snapshots `inv.stock_balance` quantities at creation (`CYCLE`/`FULL`/`SPOT`), records counted quantities & variances via `PUT /{id}/lines`, submits (`ApprovalRequestedEvent`), and enforces strict four-eyes peer approval (`INV_COUNT_APPROVE`, `approver != submitter`) with mandatory `Idempotency-Key` posting non-zero variances via `MovementKind.COUNT_ADJUST`.
- Updated `InventoryOwnershipTest` regex and added `TransferValidationUnitTest`, `StockCountValidationUnitTest`, and `TransferAndStockCountApiIT`.

### 1.3 Phase 2c-3 — PMS Web UI (`PMS/pms-web`)
- Enabled `Warehouse → Transfers` (`/warehouse/transfers`, `TransfersPage`) and `Warehouse → Stock counts` (`/warehouse/counts`, `StockCountsPage`), sending `Idempotency-Key` on transfer create/post and count create/save/approve actions.
- Updated `features/inventory/{types.ts,api.ts}`, `lib/navigation.ts`, `lib/navigation.test.ts`, and `App.tsx`, with `TransfersPage.test.tsx` and `StockCountsPage.test.tsx`.

### 1.4 Phase 2d-flows — PMS Mobile (`PMS/pms-mobile`)
- **Offline Queue & Conflict Recovery (`command_queue.dart`, `providers.dart`, `queue_screen.dart`):**
  - Added `CommandQueue.updateAndRetry(...)`, human-readable operator statuses (`Waiting to send`, `Sending`, `Synchronized`, `Rejected by server`), and **Edit & resend** modal recovery on rejected commands.
  - Wired 9 idempotent warehouse queue handlers (`receipt.create`, `receipt.post`, `putaway.create`, `putaway.complete`, `pallet.label`, `transfer.create`, `transfer.post`, `count.lines`, `count.submit`).
- **Warehouse Operator Screens (`lib/features/warehouse/`):**
  - `/warehouse/receive` (`ReceiveScreen` — PO receiving lookup, draft queue & post)
  - `/warehouse/putaway` (`PutawayScreen` — complete tasks, create putaway tasks, request/view SSCC pallet labels)
  - `/warehouse/transfers` (`TransferScreen` — create & post internal transfers)
  - `/warehouse/counts` (`StockCountScreen` — enter physical counts & submit counts)
- Gated all tiles on `HomeScreen` by `INV_RECEIVE` / `INV_PUTAWAY` / `INV_PALLET` / `INV_TRANSFER` / `INV_COUNT`, added `FakeApi` support in `test/helpers.dart`, and added widget coverage in `test/warehouse_flows_test.dart`.

---

## 2. Verification Summary
- **PMS Backend (`PMS/pms-backend`):** `.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"` -> **Tests run: 117, Failures: 0, Errors: 0, Skipped: 0 (`BUILD SUCCESS`)**; `.\mvnw.cmd test-compile` -> **296 main + 117 test files compiled cleanly** (`*IT` & `SsccTest` await Docker Desktop).
- **PMS Web (`PMS/pms-web`):** `npm run lint` (0 errors), `npx tsc --noEmit` (0 errors), `npm run build` (**1,321 modules transformed cleanly**), `npx vitest run` (**68 files passed, 288 tests passed**).
- **PMS Mobile (`PMS/pms-mobile`):** `flutter analyze --no-pub` (**No issues found!**), `flutter test --no-pub` (**58/58 passed**).

**Remaining outside 2c-3 / 2d-flows software scope:** encrypted offline storage (`A7`) and physical Android device / scanner verification prior to warehouse production floor rollout.
