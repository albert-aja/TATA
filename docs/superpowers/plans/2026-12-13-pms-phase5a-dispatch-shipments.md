# PMS Phase 5a — Dispatch & Shipments Summary

**Date:** 2026-12-13  
**Branch:** `main`  
**Scope:** Finished-goods dispatch, pallets/loading, transfer-type-aware shipments (no pricing/valuation/tax per A5), `IN_TRANSIT_OUT` inventory postings, `pms.shipment.dispatched` outbox events, and `pms-web` Shipping UI.

## 1. Database Migration (`V22__dispatch_shipments.sql`)
- Widened `inv.pallet.status` to `varchar(15)` allowing `OPEN`, `CLOSED`, `STAGED`, `LOADED`, `DISPATCHED`, and `CONSUMED`.
- Added nullable `shipment_id` column on `inv.pallet_movement` to link staging/loading/dispatch movements to a shipment.
- Created `inv.ship_to_party` (org-scoped external customers / intercompany plants / contractors, `party_type`, address/contact metadata; zero pricing/payment fields).
- Created `inv.shipment` (factory-scoped outbound shipment header with `transfer_type`, `shipment_status`, optional `ship_to_party_id`, carrier/vehicle/driver metadata, dispatch/receipt/close timestamps; zero price/valuation/tax columns per A5).
- Created `inv.shipment_pallet`, `inv.shipment_line`, and `inv.shipment_line_serial`.
- Seeded permissions `SHIP_VIEW`, `SHIP_MANAGE`, `SHIP_DISPATCH`, `SHIP_INTERCOMPANY` (`SUPER_ADMIN` & `FACTORY_MANAGER` granted all 4; `VIEWER` granted `SHIP_VIEW`).

## 2. Backend (`com.pms.inventory`)
- `Pallet.java`: Updated `status` column length to `15`.
- `ShipmentValidation.java`: Added `TransferType`, `ShipToPartyType`, `ShipmentStatus`, `deriveTransferType`, `requireStatus`, and `validateLineSerials`.
- `ShipmentDtos.java`: Added `ShipToPartyRequest/Response`, `ShipmentCreateRequest`, `ShipmentLineInput`, `LoadShipmentRequest`, `IntercompanyAckRequest`, `ConfirmReceiptRequest`, `ReceiveLineInput`, `ShipmentDetailResponse`, and `ShipmentSummaryResponse`.
- `ShipmentService.java` & `ShipmentController.java`:
  - `/api/v1/ship-to-parties`: Org-wide ship-to party management (`SHIP_VIEW` read, `SHIP_MANAGE` mutations).
  - `/api/v1/shipments`: Factory-scoped `create`, `pick`, `stage`, `load` (pallet & serial loading verification), `dispatch` (mandatory `Idempotency-Key`, `DISPATCH_OUT` + `DISPATCH_CONFIRM` posting to `IN_TRANSIT_OUT`, dormant `pms.shipment.dispatched` outbox event with zero valuation fields), `acknowledge-intercompany` (`SHIP_INTERCOMPANY`), `confirm-receipt` (mandatory `Idempotency-Key`, derecognizes `IN_TRANSIT_OUT` and transitions serials to `DISPATCHED`), `close`, and `cancel`.

## 3. Web UI (`PMS/pms-web/src/features/shipping/`)
- Added `types.ts`, `api.ts`, `hooks.ts`, `ShipToPartyListPage.tsx` (`/shipping/parties`), `ShipmentListPage.tsx` (`/shipping/shipments`), `ShipmentDetailPage.tsx` (`/shipping/shipments/:id`), and `ShippingPages.test.tsx`.
- Added `Shipping` navigation group (`SHIP_VIEW`) in `lib/navigation.ts` and routes in `App.tsx` (with test coverage in `lib/navigation.test.ts`).

## 4. Verification
- **Backend unit/ArchUnit/ownership (`.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"`):** 98 tests run, 0 failures, 0 errors, 0 skipped (`StandaloneArchitectureTest` 27/27, `InventoryOwnershipTest`, `ShipmentValidationUnitTest`, `MigrationFilesTest`).
- **Backend compile (`.\mvnw.cmd test-compile`):** 254 main + 100 test source files compiled cleanly (`ShipmentApiIT`, `ShipmentIsolationIT`, and existing `*IT` await Docker Desktop).
- **Web (`npm run lint`, `npm run build`, `npx vitest run --testTimeout=30000 --maxWorkers=2`):** 0 lint errors, clean production build (`1304 modules transformed`), 62 test files / 274 tests passed.
