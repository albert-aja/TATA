# PMS Phase 4b — NCR, Rework Requests, Supplier Returns & Recall Foundation (plan & verification)

Branch: `main` (vertical slice 4b of Phase 4). Flyway `V19`.

## Tasks
- [x] **Task 1 (`V19__ncr_returns_recall.sql`):** Extend `inv.stock_ledger.movement_kind` check constraint with `RETURN_TO_SUPPLIER`; create `qc.ncr`, `qc.rework_request`, `qc.recall`, `qc.recall_subject`, `qc.recall_finding`, append-only `qc.recall_log` (trigger-guarded), `proc.supplier_return`, `proc.supplier_return_line`, `proc.supplier_return_serial`; seed `QC_NCR_MANAGE`, `QC_NCR_APPROVE`, `QC_RECALL_MANAGE` and grant to `SUPER_ADMIN` and `FACTORY_MANAGER`.
- [x] **Task 2 (Trace seams & movement kind):** Add `MovementKind.RETURN_TO_SUPPLIER` (outside `OPERATIONAL_OUT_KINDS` so quarantined/rejected lots can be returned); extend `InventoryTraceQuery` (`findLotById`, `findSerialById`, `findPalletById`, `findLotStockLocations`); add `ProductionGenealogyPort` (`com.pms.platform.trace`) + `WorkOrderGenealogyPortAdapter` (`com.pms.wo`).
- [x] **Task 3 (NCR, Rework & Recall in `com.pms.qc`):** Implement `QcPhase4bDtos`, `QcPhase4bValidation`, `NcrService`/`Controller` (four-eyes approval, `USE_AS_IS` → `AVAILABLE`, `SCRAP` → `REJECTED`, `REWORK` → auto-creates `qc.rework_request` + `QUARANTINE` + close gate, `RETURN_TO_SUPPLIER`, NCR attachments), and `RecallService`/`Controller` (multi-hop BFS trace across WO/warehouse/pallets, bulk lot quarantine, finding updates, append-only `recall_log`).
- [x] **Task 4 (Supplier Return in `com.pms.procurement`):** Implement `SupplierReturnDtos`, `SupplierReturnValidation`, `SupplierReturnService`/`Controller` (draft/submit/four-eyes approve/reject/cancel, idempotent `dispatch` posting `RETURN_TO_SUPPLIER` negative ledger entries via `InventoryPostingService`, `close`).
- [x] **Task 5 (Backend tests):** Update `StandaloneArchitectureTest`, `QcOwnershipTest`, `ProcurementOwnershipTest`; add `QcPhase4bValidationTest`, `SupplierReturnValidationTest`, `NcrReworkApiIT`, `RecallApiIT`, `SupplierReturnApiIT`.
- [x] **Task 6 (`pms-web` UI):** Add `/quality/ncr`, `/quality/ncr/:id`, `/quality/recalls`, `/quality/recalls/:id`, `/procurement/supplier-returns`, `/procurement/supplier-returns/:id` routes, nav links, pages, and Vitest tests.

## Verification (2026-12-13)
- **Backend unit / ArchUnit / ownership / migration (`.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"`):** **85 tests run, 0 failures, 0 errors**.
- **Backend compilation (`.\mvnw.cmd test-compile`):** **216 main files + 91 test files compiled cleanly**.
- **Backend Testcontainers `*IT` (`NcrReworkApiIT`, `RecallApiIT`, `SupplierReturnApiIT`, etc.):** Compiled cleanly; **not executed yet** because Docker Desktop daemon is not running in this environment.
- **`pms-web` (`npm test -- --run`, `npm run lint`, `npm run build`):** **59 test files / 262 tests passed**, ESLint clean, TypeScript + Vite build clean.
