# pms-mobile

TATA Production mobile app (Flutter). **Phase 3d + 3e complete** across stacked branches (`feat/pms-phase3d-mobile-wo` .. `feat/pms-phase3e4-notifications`): login, scan, stock lookup (showing reserved/available stock), adjustment draft, work orders (lookup/scan, start, complete, consume, scrap, output, defects), genealogy trace, downtime start/stop, large-touch Station mode, offline command queue (`command_id` = `Idempotency-Key` reused across retries), and notifications inbox. Verified: `flutter analyze` clean, 49/49 tests pass. Warehouse flows (receive, putaway, transfer, count, labels) come in **2d-flows**.

## Run

```powershell
cd PMS/pms-mobile
flutter pub get
flutter run `
  --dart-define=SUPABASE_URL=https://<project>.supabase.co `
  --dart-define=SUPABASE_ANON_KEY=<anon key> `
  --dart-define=API_BASE_URL=http://10.0.2.2:8081
```

`API_BASE_URL` defaults to `http://10.0.2.2:8081` (Android emulator to host `pms-backend`). Use the same Supabase project as `pms-web`. Without the Supabase values the app shows a config message.

## Test

```powershell
flutter analyze
flutter test
```

## What is in the shell

- Login with Supabase, then `GET /api/v1/me` for permissions. A valid Supabase user with no PMS staff profile is refused.
- Scan (camera) or type a serial, lot or item code. Looks up in this order: serial, lot, item. Shows stock on hand (`INV_VIEW`).
- Stock adjustment **draft** (`INV_ADJUST`) through the offline queue. A draft does not change stock until approved on the server (web).
- Work orders (`WO_VIEW` / `WO_EXECUTE`): lookup/scan, start/complete, consume, scrap, output, defect, and genealogy trace (`TraceScreen`).
- Downtime & Station mode (`DOWNTIME_VIEW` / `DOWNTIME_RECORD`, `WO_VIEW` / `WO_EXECUTE`): start/stop downtime and large-touch single-workstation operator screen (`/station`), all through the offline queue.
- Notifications (`NOTIF_VIEW`): Home bell + inbox screen with unread filter and mark-read actions.
- Offline queue (`lib/core/offline`): each command has a client `command_id` (UUID), saved in a JSON file, so it survives restart.
  - Success: DONE. 4xx business error: REJECTED, shown with the server message, user discards it. Network error, 408, 429, 5xx: stays PENDING, retry after 30 s, 2 min, 10 min, 1 h. 401: stop and sign out.
  - Only one send loop runs at a time. After a restart, SENDING goes back to PENDING.
  - Drains when the queue screen opens, on "Send now", and when the network comes back.

## Deferred / follow-ups

- **Queue is not encrypted at rest.** Design says SQLCipher/drift. `CommandStore` is an interface, so it is a swap. Do before real pilot data.
- **Backend does not read `command_id` on `POST /adjustments` yet.** The app sends it as `Idempotency-Key` header and `commandId` in the body. A retry after a lost response can create a second *draft* (no stock effect). Fix in backend (2c or later) before stock-posting commands go through the queue.
- Receive, putaway, transfer, count, label print, pallets: 2d-flows.
- Android debug build not verified on the dev machine (Android cmdline-tools and licences missing). `flutter analyze` and `flutter test` pass.
