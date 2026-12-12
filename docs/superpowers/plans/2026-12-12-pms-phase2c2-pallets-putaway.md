# PMS Phase 2c-2 — Pallets, Putaway & Labels Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Group stock on pallets with a scannable SSCC-18 identity, move a whole pallet between bins through putaway tasks that post `PUTAWAY` movements, and log label prints — plus the web pages.

**Architecture:** Pallets are a **logistics overlay** inside the `inventory` module (schema `inv`, the only writer of `inv.*`): `pallet` + `pallet_content` say *which stock sits on which pallet*, while quantities stay in the existing ledger/balances keyed by (warehouse, bin, item, lot, class). A pallet's contents always live at the pallet's bin; moving the pallet posts an OUT at the old bin and an IN at the new bin per content line through `InventoryPostingService` in one transaction, then updates the pallet and writes `pallet_movement`. No change to the balance key (the `pallet_id` in the balance key of doc 04 §6 is deliberately not introduced: it would double the stock model for no 2c need; see Rulings).

**Tech Stack:** Same as 2c-1 (Java 21, Spring Boot 4.1.1, Flyway, Testcontainers, ArchUnit; React 19, MUI 9, TanStack Query, zod, Vitest).

**Spec:** `docs/architecture/04-pms-database-design.md` §6 (pallet, pallet_content, pallet_movement, putaway_task, label_print_log, "Pallets & barcodes"), `03-integration-contracts.md` §4.5 (serial/lot/pallet are three things), `02-architecture.md` ADR-008/011/013/017, `05-roadmap-and-base-code-plan.md` Phase 2. Predecessors: 2a, 2b, 2c-1 (merged).

## Slicing

| Slice | Content |
|---|---|
| 2c-1 | Procurement and receiving — **done** |
| **2c-2 (this plan)** | Pallets (SSCC-18), pallet contents, putaway tasks, label print log, web pages |
| 2c-3 | Internal transfer, stock count |
| 2d | `pms-mobile` v0 |

Not in 2c-2: pallets on receipt lines (a received quantity is put on a pallet afterwards, from the pallet page), split/merge between pallets, parent pallets/containers, shipments/dispatch, real printer integration (a print request is **logged** and the label payload returned), reservations.

## Global Constraints

- Phase 1/2a/2b/2c-1 constraints still apply (no `com.sms`, `*Test`/`*IT`, 404 out of scope / 403 missing permission, audit in the same transaction, gate commits on test results, Docker for DB tests). Next Flyway version: **`V9`**.
- Permissions (new, `V9`; `SUPER_ADMIN` explicit): `INV_PALLET` (create pallets, edit contents, close/reopen, print labels — per warehouse scope), `INV_PUTAWAY` (create/complete/cancel putaway tasks — per warehouse scope); reads need `INV_VIEW`. `FACTORY_MANAGER`: both; `VIEWER`: none new.
- **SSCC-18:** `extension digit (0) + GS1 company prefix (config `pms.sscc.company-prefix`, 7–10 digits, default `0614141`) + serial reference (left-padded from a Postgres sequence `inv.sscc_seq`) to 17 digits + GS1 mod-10 check digit` = 18 digits, stored as `pallet.code` UNIQUE. Check digit: from the right, weights 3,1,3,1…, `(10 − sum mod 10) mod 10`; verified against the GTIN-13 `4006381333931`.
- Pallet lifecycle `OPEN` → `CLOSED` (and back to `OPEN` while it holds stock and is not on an open putaway task). Contents can only change while `OPEN`. A pallet lives in one warehouse (and optionally one bin); `bin_id` NULL means "in the warehouse, not binned".
- **Content rule:** `pallet_content(pallet_id, item_id, lot_id NULL, inventory_class, qty in base UoM, serials text[] NULL)`. Adding content requires the stock to exist at the pallet's location **and not already be on a pallet**: `Σ pallet_content` of all pallets for (warehouse, bin_key, item, lot_key, class) must stay ≤ the balance's `qty_on_hand`. Item tracking rules apply: lot-tracked ⇒ lot required (existing lot only), serial-tracked ⇒ whole quantity and exactly that many serials, each serial currently `IN_STOCK` at the pallet's location and on no pallet. Quantity > 0, base unit only.
- **Putaway task:** `OPEN` → `DONE` | `CANCELLED`. Fields: pallet, from bin (copied from the pallet when created), to bin (same warehouse, different from the current bin), assigned_to (optional staff id), `command_id` (create key), `done_command_id`. **Completing** (stock-changing) in one transaction: lock pallet row, check pallet still `CLOSED`/`OPEN` and at `from_bin`, then for each content line post `PUTAWAY` OUT at `from_bin` and `PUTAWAY` IN at `to_bin` (`sourceDocType "PUTAWAY"`, `sourceDocId` = task id, `sourceLineId` = `"<n>-out"` / `"<n>-in"`; serial items pass their serials both ways — the existing "removed serial can be received again" rule makes them `IN_STOCK` at the new bin), lines posted in balance-key order, then update `pallet.bin_id`, insert `pallet_movement`, mark `DONE`, audit. A pallet with an open task cannot have contents edited or be reopened; only one open task per pallet.
- **Idempotency-Key (user rule):** required on `POST /putaway-tasks/{id}/complete` (stock change; `done_command_id` unique; replay = original with `duplicate = true`; other person or other task = 409; missing = 400). Optional (honoured when sent, `command_id` unique, 200 + `duplicate` on replay, 409 on key reuse by another person/target) on `POST /pallets`, `POST /putaway-tasks`, `POST /pallets/{id}/labels`. Content edits, close/reopen and cancel are state changes on an existing document and exempt. Concurrent same-key requests serialize with `Idempotency.lock`.
- **Labels:** `POST /pallets/{id}/labels {copies 1–20, format "SSCC"}` appends `inv.label_print_log(id, pallet_id, requested_by, requested_at, copies, format, command_id)` and returns the label payload `{code, human, barcodeText "(00)<sscc>", lines:[{itemCode, itemName, lotNo, qty, uom}]}`; no printer I/O.
- Dependency direction unchanged: only `inventory` writes `inv.*`; `procurement` and `item` never depend on pallets. `GET /pallets/{id}` returns `consistent` (contents vs balances at the pallet's bin) so drift is visible.
- Web: same rules as before (UI only hides, English copy, `sx`, `en-US` numbers). Post/complete calls send an `Idempotency-Key` and keep it across retries of the same attempt.

## Review Focus

1. **Overlay drift:** content never exceeds unpalletized stock; a withdrawal (adjustment/other) that would cut into palletized quantity must not silently break putaway — putaway fails atomically with "insufficient stock", and `consistent` shows false — Tasks 3, 5.
2. **Putaway atomicity and idempotency:** a failing line leaves no ledger/balance/lot/serial/pallet change; the same key twice, concurrent completes, and complete vs cancel/edit give exactly one movement — Task 5.
3. **Serial/lot integrity through a move:** serial items end `IN_STOCK` at the new bin with their lot and class intact; ledger reconciles (`/stock/reconcile` empty) after any sequence of putaways — Task 5, 6.
4. **Scope isolation** on every pallet/putaway/label endpoint (warehouse-only, factory, other factory), ids in bodies (`toBinId`, `itemId`, `lotId`, `palletId`) — Task 6.
5. **SSCC:** unique under concurrency, correct check digit, stable format — Task 2.
6. **State rules:** edit only OPEN; no edit/reopen with an open task; one open task per pallet; to-bin in same warehouse and ≠ current — Tasks 3, 4.

---

### Task 1: Schema, permissions, SSCC generator
**Files:** Create `V9__pallets_putaway.sql`, `inventory/Sscc.java` (+ `SsccProperties`), tests `PalletSchemaIT`, `SsccTest`.
**Interfaces:** Produces schema additions in `inv`: `pallet(id, code UNIQUE varchar(18), factory_id, warehouse_id, bin_id NULL, status OPEN|CLOSED, label_printed_at NULL, command_id UNIQUE NULL, +audit/version)`, `pallet_content(id, pallet_id→, item_id→item.item, lot_id NULL→inv.lot, inventory_class, qty numeric(18,4) >0, serials text[] NULL, UNIQUE(pallet_id,item_id,lot key,class))`, `pallet_movement(id, pallet_id→, from_bin_id NULL, to_bin_id NULL, putaway_task_id NULL, at, by, command_id NULL)`, `putaway_task(id, no UNIQUE, factory_id, warehouse_id, pallet_id→, from_bin_id NULL, to_bin_id, status OPEN|DONE|CANCELLED, assigned_to NULL, command_id UNIQUE NULL, done_command_id UNIQUE NULL, created_by, done_by, done_at, +audit/version)` with a partial unique index "one OPEN task per pallet", `label_print_log(...)`, sequence `inv.sscc_seq`, the 2 permissions + grants. `Sscc.next(): String` (18 digits) and `Sscc.checkDigit(String digitsWithoutCheck): int`.
- [ ] Tests first (`SsccTest`: check digit of `400638133393` is 1; `next()` returns 18 digits starting with `0`+prefix, check digit valid, 1000 sequential codes unique; `PalletSchemaIT`: constraints above, one open task per pallet, permission seeds). RED → implement → GREEN → commit `feat(pms): add pallet schema and SSCC generator`.

### Task 2: Pallet API (create, list, get, close/reopen)
**Files:** `inventory/{Pallet, PalletRepository, PalletDtos, PalletService, PalletController}.java`, test `PalletApiIT`.
**Interfaces:** `GET /api/v1/pallets?warehouseId=&status=&code=` (scope-filtered by `INV_VIEW`), `GET /api/v1/pallets/{id}` (with contents + `consistent`), `POST /api/v1/pallets {warehouseId, binId?}` (`INV_PALLET`, optional Idempotency-Key), `POST /{id}/close`, `POST /{id}/reopen`. Code generated server-side. Audit `PALLET_CREATED/CLOSED/REOPENED`.
- [ ] `PalletApiIT`: create returns valid SSCC, bin must belong to the warehouse (422), scope/permission matrix (404/403), idempotent create (same key twice → one pallet, `duplicate`, other person → 409), concurrent creates → distinct codes, close/reopen rules (not reopen with open task — covered again in Task 4). RED → implement → GREEN → commit.

### Task 3: Pallet contents
**Files:** extend `PalletService/Controller`, test `PalletContentsIT`.
**Interfaces:** `PUT /api/v1/pallets/{id}/contents {lines:[{itemId, lotNo? | lotId?, inventoryClass?, qty, serials?[]}]}` replaces the content set while `OPEN` and without an open task; validation per the Content rule (sum over all pallets ≤ balance; lot exists for the item; serial rules; qty > 0; base unit; lines unique by key); `GET` shows `consistent`.
- [ ] `PalletContentsIT`: happy path (plain, lot, serial items); cannot exceed unpalletized balance (two pallets competing → second 422); lot/serial rules; serial already on another pallet 422; edits on CLOSED pallet → 409; a later adjustment-out that cuts into palletized stock is allowed by the ledger but flips `consistent` to false; concurrent adds that together exceed the balance → exactly one wins (lock the balance rows in key order). RED → implement → GREEN → commit.

### Task 4: Putaway tasks (create, list, cancel)
**Files:** `inventory/{PutawayTask, PutawayTaskRepository, PutawayDtos, PutawayService, PutawayController}.java`, test `PutawayTaskApiIT`.
**Interfaces:** `GET /api/v1/putaway-tasks?status=&warehouseId=&palletId=`, `GET /{id}`, `POST /api/v1/putaway-tasks {palletId, toBinId, assignedTo?}` (`INV_PUTAWAY`; number `PUT` via `NumberingService`; optional key), `POST /{id}/cancel`. Rules: pallet must have content, to-bin in the pallet's warehouse and ≠ current bin, one open task per pallet (409), pallet in scope.
- [ ] Tests for all rules, scope matrix, idempotent create, cancel only while OPEN. RED → implement → GREEN → commit.

### Task 5: Complete putaway (posting)
**Files:** extend `PutawayService/Controller`, test `PutawayCompleteIT`.
**Interfaces:** `POST /api/v1/putaway-tasks/{id}/complete` with **required** `Idempotency-Key`, behaviour per Global Constraints. Response = task with `duplicate`.
- [ ] Tests: moves stock (plain, lot, serial with status/lot/class preserved), pallet bin updated, `pallet_movement` written, ledger has paired OUT/IN, reconcile clean, replay of the same key = one posting (`duplicate`), missing key 400, other key on a done task 409, concurrent completes with one key post once, complete vs cancel race (one wins), insufficient stock (withdrawn meanwhile) → 422 and nothing changed, failure in the second content line rolls back the first, scope 404/403. RED → implement → GREEN → commit.

### Task 6: Labels, isolation and architecture tests
**Files:** extend `PalletController` with `POST /pallets/{id}/labels`; tests `PalletLabelIT`, `PalletIsolationIT`, extend ArchUnit/ownership tests.
- [ ] Label payload + log row + optional-key idempotency; isolation matrix (factory A/B, warehouse-only, no-permission) across pallets, contents, tasks, labels incl. foreign ids in bodies; reconcile after a random sequence of putaways; ArchUnit: `procurement`/`item` do not depend on pallet classes (existing rules cover direction; add the pallet-specific source-grep for `inv.pallet` outside inventory). Mutation-check the new rules. Full backend suite green. Commit.

### Task 7: Web — pallets
**Files:** `PMS/pms-web/src/features/pallets/{types,api,hooks}.ts`, `PalletListPage`, `PalletDetailPage` (contents editor, close/reopen, print label dialog with barcode text), `PalletCreateDialog`, tests; nav entries under Warehouse (`Pallets`, `Putaway`, permission `INV_VIEW`), routes.
- [ ] Tests first: list/filter by status and code search, create (warehouse/bin), detail shows contents + consistency warning, contents editor validation (qty, lot, serial count), edit hidden unless `INV_PALLET` and pallet OPEN, label dialog calls the API and shows payload. RED → implement → `npm test && npm run lint && npm run build` → commit.

### Task 8: Web — putaway
**Files:** `PutawayListPage`, `PutawayDetailPage`, `PutawayCreateDialog` (from a pallet), tests.
- [ ] Tests first: list with filters; create from pallet with bin choice limited to the warehouse; detail with Complete / Cancel gated by `INV_PUTAWAY`; Complete sends an `Idempotency-Key` and reuses it on retry; failure message shown, page stays; duplicate response handled. RED → implement → full web checks → commit.

### Task 9: Docs and verification
- [ ] Update `04` §6 ("Phase 2c-2 decisions": overlay model, SSCC, putaway posting, ruling on `pallet_id` not in balance key), `05` roadmap, READMEs. Verify backend + web suites, `git diff main..HEAD -- SMS` empty, `com.sms` grep. Commit `docs(pms): mark phase 2c-2 complete`.

---

## Final review (executing-plans)
After Task 9: `review-package`, one fresh opus reviewer with the Review Focus above and the ledger rulings, ONE fix pass (each fix RED→GREEN, full suite), minors to the ledger, workspace removal, report "Rulings I made" / "Deferred minors", ask whether to merge.
