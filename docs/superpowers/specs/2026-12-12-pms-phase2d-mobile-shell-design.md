# PMS Phase 2d (shell) — `pms-mobile` Design

Date: 2026-12-12 · Status: approved by user instruction ("execute 2d shell") · Size: project, short design

## Intent
Start `PMS/pms-mobile` (Flutter) now, while Phase 2c (receive, putaway, transfer, count) is built by another agent. The shell proves login, scope-aware session, scanning, offline queue and stock lookup against APIs that **already exist** (2a/2b). Warehouse flows are added after 2c merges (**2d-flows**, separate plan).

## Goals
- Staff login via Supabase (same issuer as `pms-web`); token sent to `pms-backend`; `/api/v1/me` loads name, permissions, grants.
- Scan (camera barcode/QR, plus manual entry) to look up an item/lot/serial and show stock (`GET /stock`, `/lots`, `/serials`, `/items`).
- Offline command queue: every queued command has a client `command_id` (UUID) = server idempotency key; persisted locally; retried with backoff; server business errors mark the command REJECTED (never silently dropped); user can see and discard.
- Prove the queue end-to-end with one real command type: **stock adjustment draft** (`POST /adjustments`, needs `INV_ADJUST`). Confirm during build whether the API accepts a client `command_id`; if not, note it as a 2c/backend follow-up, do not change backend here.
- Brand: TATA assets from `assets/` (company TATA); app name per user's naming memory.

## Non-goals
Receive, putaway, transfer, count, label print, pallets/SSCC, production/QC screens, push, biometrics, backend changes.

## Anti-goals
No coupling to `SMS/workerapp-mobile` code (copy design only, per doc 01). No stock-changing action that can post twice. No secrets in the repo.

## Constraints
- Do not touch `PMS/pms-backend` or `pms-web` (2c agent works there). Only new folder `PMS/pms-mobile` plus small README/docs edits.
- Scope model: UI hides actions the user lacks permission for; server is authority.
- Server authoritative: conflicts come back as errors and are shown.

## Approaches considered
1. 2c first, then 2d — safest but idle wait.
2. **Shell now (chosen by user)** — independent folder, tests offline design early.
3. Full flows on mocks — mismatch risk with real 2c APIs.

## Decisions (my calls — user can override)
- Stack, matching worker app: Flutter 3.44, Riverpod, dio, go_router, `mobile_scanner`.
- Auth: `supabase_flutter`; config via `--dart-define` (`SUPABASE_URL`, `SUPABASE_ANON_KEY`, `API_BASE_URL`, default `http://10.0.2.2:8081`).
- Layers: `core/{config,network,auth,offline,scanner}`, `features/{login,home,stock_lookup,adjustment}`.
- Offline store (changed during build): JSON file behind a `CommandStore` interface (drift was dropped: extra codegen and an end-of-life sqlite package for a small queue). In-memory fake in tests. **Encryption at rest is deferred**; the interface keeps SQLCipher a swap.
- Queue states: PENDING → SENDING → DONE | REJECTED (4xx business) ; network/5xx stays PENDING with backoff.
- Tests: unit (queue, retry, api errors), widget (login, lookup). `flutter analyze` and `flutter test` must pass.

## Left to builder
Exact screens layout, theme from brand colours, package versions.

## Exit
`flutter analyze` clean, `flutter test` green, app builds (`flutter build apk --debug` if Android SDK present, else analyze/test only and say so); README documents run and the 2d-flows follow-up.
