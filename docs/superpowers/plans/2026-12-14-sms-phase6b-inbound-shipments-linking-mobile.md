# SMS Phase 6b: Core Inbound Shipments, Product/Location Linking & Mobile Receipt (`V47`)

> **Status:** Complete on `main` (2026-12-14). `SMS/core-backend`, `SMS/sms-web`, and `SMS/workerapp-mobile` changes implemented and verified.

## Scope

Vertical slice **6b** of **Phase 6 (Optional SMS ⇄ PMS Integration)** delivers the SMS consumer, linking, store receipt expansion, admin console, and worker mobile receiving flow behind `sms.integration.enabled=false`:

1. **Additive Flyway Migration (`SMS/core-backend/src/main/resources/db/migration/V47__pms_integration_inbound_shipments.sql`) & Entities**
   - Added `legal_entity` (seeded with deterministic `DEFAULT` entity) and non-null backfilled `store.legal_entity_id` (`Store.java`).
   - Added external source-trace columns on `stock_unit` (`source_system`, `external_shipment_id`, `external_shipment_line_id`, `external_shipment_unit_index`, `external_pallet_code`, `external_lot_no`, `external_serial_no`, `external_item_code`, `external_factory_ref`, indexed + idempotency unique index `uq_stock_unit_ext_line_unit`) in `StockUnit.java`.
   - Added `integration_partner`, `integration_outbox_event`, `integration_inbox_event`, `integration_delivery_log`, `pms_product_link`, `pms_location_link`, `inbound_shipment`, `inbound_shipment_line`, and `inbound_shipment_line_serial`.
   - Seeded `PMS_INTEGRATION_VIEW`, `PMS_INTEGRATION_MANAGE`, and `INBOUND_RECEIPT_MANAGE` permissions.

2. **SMS Integration Module (`com.sms.integration`)**
   - `IntegrationProperties`, `application.yml`, `SmsBackendApplication` — `sms.integration.enabled=false` standalone default with partner secret resolution (`partnerSecrets` / `SMS_INTEG_SECRET_*`).
   - `SecurityConfig` — dedicated `@Order(0)` stateless chain for `/integration/v1/**` (HMAC-only, never Supabase user JWTs).
   - `HmacIntegrationAuth`, `IntegrationOutboxService`, `IntegrationOutboxSender`, `HttpIntegrationOutboxSender`, `IntegrationOutboxDispatcher` — shared `v1=<hex>` HMAC-SHA256 transport with backoff retry & delivery logging.
   - `PmsLinkResolver` — explicit destination (`pms_location_link`) and product/UoM ratio (`pms_product_link`) lookup by factory, store, item code, GTIN, effective dates, and priority.
   - `IntegrationPartnerInboundController` & `IntegrationPartnerInboundService` (`/integration/v1/partners/handshake`, `/integration/v1/events`) — `event_id` inbox deduplication, `pms.shipment.dispatched` & `pms.shipment.cancelled` handling, and discrepancy flagging (`UNMAPPED_LOCATION`, `UNMAPPED`, `MISSING_SERIAL`, `DUPLICATE_SERIAL`).
   - `InboundShipmentReceiptService`, `IntegrationAdminService`, & `IntegrationAdminController` (`/api/v1/pms-integration/*`) — `remapShipment`, `receiveShipment` (expanding received quantities into discrete `StockUnit` + `StockMovement(RECEIVING)` rows and enqueueing `sms.goods.received` / `sms.goods.rejected` v1 in the same DB transaction; enforcing explicit `intercompanyAcknowledged` on `INTERCOMPANY` transfers), and `rejectShipment`.
   - Unit tests: `HmacIntegrationAuthTest` and `InboundShipmentReceiptServiceTest`.

3. **SMS Web Integration Console (`SMS/sms-web`)**
   - Created `src/features/integration/` (`types.ts`, `api.ts`, `PmsIntegrationPage.tsx` with 4 tabs: Inbound Shipments, Product Links, Location Links, Partners & Outbox; `PmsIntegrationPage.test.tsx`).
   - Wired `/pms-integration` route in `App.tsx`, `AppLayout.tsx`, `CommandPalette.tsx`, updated `AppLayout.test.tsx`, and added full EN/ID translations in `src/lib/locale.ts`.

4. **SMS Worker Mobile Receiving (`SMS/workerapp-mobile`)**
   - Added 17 `inbound*` EN/ID `.arb` keys (`app_en.arb`, `app_id.arb`) and regenerated `app_localizations*.dart`.
   - Created `InboundReceivingService` and `InboundReceiptScreen` (`/inbound-receiving`, wired in `app_router.dart` and `worker_home_screen.dart`) supporting **Factory Shipments** (inspect, barcode/serial scan, qty adjustment, intercompany acknowledgement) and **Supplier POs** (`Receive & Finalize PO`).
   - Added `test/features/inventory/inbound_receipt_screen_test.dart`.

## Verification

- **SMS Backend (`SMS/core-backend`)**: `.\mvnw.cmd test "-Dtest=!*IntegrationTest,!SmsBackendApplicationTests"` → **253 tests run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`)**.
- **SMS Web (`SMS/sms-web`)**:
  - Targeted ESLint on Phase 6b changed files → **0 errors, 0 warnings**; `tsc --noEmit` → **0 errors** in changed files; `npx vite build` → **13,559 modules transformed** (`built in 40.70s`).
  - Vitest focused regression (`AppLayout.test.tsx`, `PmsIntegrationPage.test.tsx`, `CustomerDetailPage.test.tsx`, `locale.test.tsx`) → **4 files / 12 tests passed (12/12)**; full sweep had **38 functional test files / 124 tests passing**, zero uncovered localization strings in Phase 6b files, failing only on pre-existing untouched legacy items (`localizationCoverage.test.ts` on `TruckListPage.tsx` etc. and a parallel worker timeout in `CustomerDetailPage.test.tsx` resolved on focused rerun).
- **SMS Worker Mobile (`SMS/workerapp-mobile`, Flutter 3.50.1)**:
  - `flutter analyze --no-pub` → **0 errors/warnings** (2 Flutter-generated deprecation `info` notices in `app_localizations.dart`).
  - `inbound_receipt_screen_test.dart` & ARB coverage test → **2/2 passed** (pre-existing untouched `operational_task_test.dart`, `widget_test.dart`, and Q.30 widget tests have 11 pre-existing layout/localizations failures; 37 tests pass across full suite).
