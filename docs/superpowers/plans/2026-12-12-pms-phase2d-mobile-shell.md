# PMS Phase 2d (shell) — pms-mobile Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (native, this session). Steps use checkbox syntax.

**Goal:** Flutter app `PMS/pms-mobile` with login, `/me` session, scan + stock lookup, and an offline command queue proven by a stock-adjustment draft command.

**Architecture:** Riverpod providers over a `PmsApi` (dio + Supabase token), a `CommandQueue` over a `CommandStore` interface (drift impl + in-memory fake for tests), go_router with auth redirect. No backend or pms-web changes.

**Tech Stack:** Flutter 3.44, flutter_riverpod, dio, go_router, supabase_flutter, mobile_scanner, drift + sqlite3_flutter_libs, uuid, flutter_test.

**Spec:** `docs/superpowers/specs/2026-12-12-pms-phase2d-mobile-shell-design.md`

## Global Constraints
- Touch only `PMS/pms-mobile/**` and README lines. Do not edit `pms-backend` or `pms-web` (Phase 2c agent works there).
- No `package:sms*`/SMS code import. Config only via `--dart-define` (`SUPABASE_URL`, `SUPABASE_ANON_KEY`, `API_BASE_URL` default `http://10.0.2.2:8081`). No secrets committed.
- Every queued command carries client `command_id` (UUID v4). States: PENDING → SENDING → DONE | REJECTED.
- Server errors 4xx (not 401/408/429) = REJECTED, never retried. Network error / 5xx / 408 / 429 = stays PENDING with backoff 30s, 2m, 10m, 1h. 401 = stop and sign out.
- `flutter analyze` clean and `flutter test` green before each commit. Commit trailer per session attribution.

## Review Focus
- Queue survives app restart (persisted, SENDING reset to PENDING on startup).
- Same command never sent twice concurrently (single drain loop).
- Offline at login screen: clear message, no crash.
- User without `INV_ADJUST`: adjustment action hidden.
- Scan returns unknown code / empty input: "not found", no crash.

---

### Task 1: Scaffold, config, brand
**Files:** Create `PMS/pms-mobile/` via `flutter create --org com.pms --project-name pms_mobile --platforms android,ios .`; `lib/core/config/app_config.dart`; `lib/core/theme/app_theme.dart`; `test/app_config_test.dart`.
**Produces:** `AppConfig { static const supabaseUrl, supabaseAnonKey, apiBaseUrl }`; `buildTheme() -> ThemeData`.
- [ ] Test `apiBaseUrl` default equals `http://10.0.2.2:8081`.
- [ ] Scaffold, add dependencies, copy TATA symbol from `assets/tata-logo-symbol.jpeg` to `pms-mobile/assets/`, declare in pubspec.
- [ ] Implement config and theme (brand colours read from `assets/tata-brand-architecture-colors-typography.jpeg`).
- [ ] Run `flutter test`, `flutter analyze` → pass. Commit `feat(pms-mobile): scaffold app`.

### Task 2: API client and errors
**Files:** `lib/core/network/pms_api.dart`, `lib/core/network/api_error.dart`, `test/pms_api_test.dart`.
**Consumes:** `AppConfig`. **Produces:**
`class PmsApi { PmsApi(Dio dio); Future<Me> me(); Future<List<StockRow>> stock({UUID? warehouseId, itemId, lotId, binId}); Future<List<LotRow>> lots({itemId}); Future<List<SerialRow>> serials({serialNo}); Future<List<ItemRow>> items({query}); Future<void> createAdjustmentDraft(Map body, {required String commandId}); }`
`sealed class ApiError { Network, Unauthorized, Business(int status,String message), Server }` + `ApiError.from(DioException)`.
- [ ] Tests with a fake HTTP adapter: 401→Unauthorized, 422→Business with server `message`, 503→Server, timeout→Network; `createAdjustmentDraft` sends header `Idempotency-Key: <commandId>` and body field `commandId`.
- [ ] Implement; Bearer token added by interceptor from an injected `Future<String?> Function()`.
- [ ] Pass; commit.

### Task 3: Offline command queue
**Files:** `lib/core/offline/command.dart`, `command_store.dart`, `drift_command_store.dart`, `command_queue.dart`, `test/command_queue_test.dart`.
**Produces:** `enum CommandStatus {pending,sending,done,rejected}`; `class Command {String commandId,type; Map payload; CommandStatus status; int attempts; DateTime nextAttemptAt; String? error}`; `abstract class CommandStore {Future<void> insert(Command); Future<List<Command>> due(DateTime now); Future<void> update(Command); Future<List<Command>> all(); Future<void> delete(String commandId); Future<void> resetSending();}`; `class CommandQueue {CommandQueue(CommandStore, Future<void> Function(Command) sender, {Clock}); Future<Command> enqueue(String type, Map payload); Future<void> drain(); Future<void> discard(String id)}`.
- [ ] Tests (in-memory store): enqueue assigns UUID and PENDING; drain success → DONE; sender throws `ApiError.Business` → REJECTED with message, not retried on next drain; `Network`/`Server` → PENDING, attempts+1, `nextAttemptAt` per backoff table; `Unauthorized` → stays PENDING and rethrown; two concurrent `drain()` calls send once; `resetSending()` turns SENDING into PENDING.
- [ ] Implement queue with a mutex flag; drift store + table `commands`; DB opened lazily.
- [ ] Pass; commit.

### Task 4: Auth session and routing
**Files:** `lib/core/auth/auth_controller.dart`, `lib/app/router.dart`, `lib/features/login/login_screen.dart`, `test/login_screen_test.dart`.
**Consumes:** `PmsApi.me()`. **Produces:** `authControllerProvider` exposing `AuthState {signedOut, loading, signedIn(Me)}`, `signIn(email,password)`, `signOut()`; `Me {fullName, permissions Set<String>, grants}` with `bool can(String perm)`.
- [ ] Widget tests: invalid credentials show error text; network failure shows "No connection"; success navigates to `/`.
- [ ] Implement with supabase_flutter (inject an `AuthGateway` interface so tests fake it); router redirects signed-out to `/login`; 401 from API triggers `signOut()`.
- [ ] Pass; commit.

### Task 5: Home + scan + stock lookup
**Files:** `lib/features/home/home_screen.dart`, `lib/core/scanner/scan_screen.dart`, `lib/features/stock_lookup/stock_lookup_screen.dart`, `test/stock_lookup_test.dart`.
**Produces:** `resolveCode(String code) -> Future<LookupResult>` (tries serial, then lot, then item code); `LookupResult {notFound | item | lot | serial}`.
- [ ] Tests: unknown code → `notFound` and "Not found" text; empty/whitespace input rejected before any request; serial match shows item + bin + class.
- [ ] Implement: camera scan via `mobile_scanner` plus manual text field; results list from `stock(...)`.
- [ ] Pass; commit.

### Task 6: Adjustment draft via queue
**Files:** `lib/features/adjustment/adjustment_screen.dart`, `lib/features/adjustment/queue_screen.dart`, `test/adjustment_test.dart`.
- [ ] Tests: user without `INV_ADJUST` sees no adjustment action; submit with empty qty or qty 0 shows error and enqueues nothing; valid submit enqueues one `adjustment.create` command and shows it in queue screen; REJECTED row shows server message and a Discard button.
- [ ] Implement screens; queue screen drains on open and on connectivity regain (`connectivity_plus`); sender maps `adjustment.create` → `PmsApi.createAdjustmentDraft`.
- [ ] Pass; commit.

### Task 7: Docs and final check
**Files:** `PMS/pms-mobile/README.md`; one-line edit in `PMS/README.md` status.
- [ ] README: run with dart-defines, test command, queue behaviour, **deferred: SQLCipher encryption, receive/putaway/transfer/count/labels (2d-flows after 2c)**, and note to verify adjustment `commandId` support in backend.
- [ ] Run `flutter analyze`, `flutter test`, and `flutter build apk --debug` if Android SDK exists; report what ran. Commit `docs(pms-mobile): readme and status`.
