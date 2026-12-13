# PMS Phase 4a — Quality Core (plan & verification)

Branch: `main` (vertical slice 4a of Phase 4). Flyway `V18`.

## Tasks
- [x] **Task 1 (`V18__quality_core.sql`):** Create `qc` schema (`defect_code` with 5 seeded codes, `inspection_plan` + partial unique active indexes per item/category, `checklist_item`, `inspection`, `inspection_result`, `defect`, `attachment`), extend `proc.goods_receipt_line` with `lot_id` and `qc_status`, seed `QC_VIEW`, `QC_PLAN_MANAGE`, `QC_INSPECT`, `QC_OVERRIDE` permissions and role grants.
- [x] **Task 2 (Platform seams & storage):** Add `IncomingQcGate` (`com.pms.platform.qc`), `QcInspectionCompletedEvent` (`com.pms.platform.events`), `AttachmentStore` + `LocalAttachmentStore` (`com.pms.platform.storage`, `pms.storage.local-dir`), and `QC_FAILED` listener in `NotificationEventListener`.
- [x] **Task 3 (Item, Inventory, Procurement extensions):** Add `categoryId` + `findCategory` to `ItemInfo`/`ItemQuery`/`ItemQueryService`; add `initialStatus` to `LotSpec` + `QUARANTINE` support in `InventoryPostingService`; add `status` to `LotQuery.LotInfo`; add `LotStatusService` (`transitionStatus`, `extendExpiry`); wire `GoodsReceiptService` to quarantine incoming lots and auto-open `INCOMING` inspections via `IncomingQcGate`, and `GoodsReceiptQcListener` to sync `proc.goods_receipt_line.qc_status`.
- [x] **Task 4 (`com.pms.qc` module):** Implement `QcDtos`, `QcValidation`, `DefectCodeService`/`Controller`, `InspectionPlanService`/`Controller`, `IncomingQcGateService`, `InspectionService`/`Controller` (idempotent completion, required checklist & critical-defect gating, `QC_OVERRIDE` conditional release & expiry extension), and `AttachmentService`/`Controller` (10 MB / MIME-validated photo/PDF upload + scoped download).
- [x] **Task 5 (Backend tests):** Extend `StandaloneArchitectureTest` (`qcUsesOnlyPublicApis`, `nobodyDependsOnQc`, `notificationUsesOnlyPlatformAndScope`), add `QcOwnershipTest`, `QcValidationTest`, `LocalAttachmentStoreTest`, and Testcontainers `*IT` tests (`QcApiIT`, `IncomingQcFlowIT`, `QcIsolationIT`).
- [x] **Task 6 (`pms-web` Quality UI):** Enable Quality nav routes (`/quality/inspections`, `/quality/plans`), add `InspectionPlanListPage`, `InspectionListPage`, `InspectionDetailPage`, update `ReceiptDetailPage` with `qcStatus` chip, and add Vitest tests.

## Verification (2026-12-13)
- **Backend unit / ArchUnit / ownership / migration (`.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"`):** **82 tests run, 0 failures, 0 errors**.
- **Backend main + IT compilation (`.\mvnw.cmd test-compile`):** **204 main files + 86 test files compiled cleanly**.
- **Backend Testcontainers `*IT` (`QcApiIT`, `IncomingQcFlowIT`, `QcIsolationIT`, `SsccTest`, etc.):** Compiled cleanly; **not executed yet** because Docker Desktop daemon is not running in this environment.
- **`pms-web` (`npm test -- --run`, `npm run lint`, `npm run build`):** **56 test files / 256 tests passed**, ESLint clean, TypeScript + Vite build clean.
