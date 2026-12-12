# PMS Phase 2b — Inventory Core Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A correct, append-only stock ledger with maintained balances, lot and serial tracking, an idempotent posting service, bins, and adjustments with four-eyes approval — plus web pages to see stock, the ledger and to run adjustments.

**Architecture:** New backend module `com.pms.inventory` (schema `inv`) that is the **only writer** of `inv.*`. Other modules will call `InventoryPostingService` (Phases 2c/3). It depends on the `item` module only through a small public API (`ItemQuery`, `UomService`) and on locations only through `platform.scope` interfaces. The `item` module learns about stock through an inverse interface (`ItemUsageChecker`) implemented by `inventory`, so the dependency stays `inventory → item`.

**Tech Stack:** Same as Phase 2a (Java 21, Spring Boot 4.1.1, Flyway, Testcontainers, ArchUnit; React 19, MUI 9, TanStack Query, zod, Vitest).

**Spec:** `docs/architecture/04-pms-database-design.md` §6 (inventory), §1 principles, `02-architecture.md` §9 + ADR-008/011, `03-integration-contracts.md` §4.4–4.5 (in-transit class, serial/lot/pallet), `05-roadmap-and-base-code-plan.md` Phase 2. Predecessors: Phase 1 and 2a (merged).

## Slicing update (Phase 2)

| Slice | Content |
|---|---|
| 2a | Item master — **done** |
| **2b (this plan)** | Bins, lots, serial units, ledger + balances + idempotent posting, adjustments with approval, stock/ledger/adjustment web pages, **RLS decision (ADR-017)** |
| 2c | **Pallets (SSCC)**, procurement lite, goods receipt, putaway, internal transfer, stock count, labels |
| 2d | `pms-mobile` v0 |

Pallets move from 2b to 2c: they exist to serve receiving/putaway/dispatch flows, so they are built with those workflows.

## Global Constraints

- Phase 1/2a constraints still apply (no `com.sms`, `*Test`/`*IT`, out-of-scope → 404, ORG-wide for global admin actions, audit in the same transaction, gate commits on test results, Docker for DB tests). Next Flyway version: `V6`.
- Permissions (new): `INV_VIEW`, `INV_ADJUST` (create/submit adjustments), `INV_ADJUST_APPROVE` (approve/reject). Evaluated **per warehouse scope**: `canWarehouse(permission, factoryId, warehouseId)`. Seeds: `SUPER_ADMIN` all three; `FACTORY_MANAGER` all three; `VIEWER` `INV_VIEW`. (`SUPER_ADMIN` must be granted explicitly in the new migration.)
- Quantities: `numeric(18,4)`. Ledger rows keep the entered `qty_delta`+`uom` and `qty_delta_base` (converted with `UomService.convert(itemId, qty, uom, baseUom, 4)`). **Balances are always in the item's base UoM.** Quantity 0 is rejected.
- Inventory classes: `RAW, WIP, FG, REJECTED, SCRAP, PACKAGING, IN_TRANSIT_OUT`. Movement kinds in this slice: `ADJUST_IN`, `ADJUST_OUT` (others are reserved by name for later slices: `RECEIPT, PUTAWAY, TRANSFER_OUT, TRANSFER_IN, ISSUE_TO_WO, RETURN_FROM_WO, CONSUME, OUTPUT, SCRAP, REJECT, COUNT_ADJUST, DISPATCH_OUT, DISPATCH_CONFIRM`). Sign of `qty_delta` must match the kind (`*_IN` > 0, `*_OUT` < 0).
- **Idempotency:** unique `(source_doc_type, source_doc_id, source_line_id, movement_kind)` on the ledger. A repeated post returns the original result with `duplicate = true` and **changes nothing**.
- **Non-negative stock:** a posting that would take a balance below 0 fails with 422 ("Insufficient stock") and leaves no ledger, balance, lot or serial rows behind.
- **Tracking rules (from the item):** lot-tracked ⇒ a lot is required on every posting; non-lot-tracked ⇒ no lot allowed; serial-tracked ⇒ quantity must be a whole number and equal the number of serial numbers supplied, serials unique per item, a negative posting needs each serial to be `IN_STOCK` at that warehouse/bin; non-serial ⇒ no serials allowed. If the item has `shelfLifeDays`, a *new* lot needs `expiresAt` or `manufacturedAt` (expiry is derived as `manufacturedAt + shelfLifeDays`).
- **Ledger is append-only** (DB trigger raising on UPDATE/DELETE, like `audit.audit_log`); corrections are reversing entries via `reverse(...)`.
- Balance key uses a nil-UUID sentinel (`00000000-0000-0000-0000-000000000000`) for "no bin"/"no lot" so one unique key works (`bin_key`, `lot_key`); ledger columns stay nullable.
- Item tracking flags (`isLotTracked`, `isSerialTracked`) **cannot be changed once the item has any ledger entry** (promised in 2a; enforced here through `ItemUsageChecker`).
- Document numbers: `ADJ` via `NumberingService.next(factoryId, factoryCode, "ADJ", factoryZone)`.
- Web: same rules as before (UI only hides; English copy; `sx`, no Stack system props; wait for dialog close in tests).

## Review Focus

1. **Duplicate posting:** the same source line + kind posted twice, including two concurrent attempts, changes balances exactly once — Task 4.
2. **No oversell / atomic failure:** concurrent withdrawals cannot drive a balance negative; any failed posting leaves no partial ledger, balance, lot or serial rows — Tasks 4, 5.
3. **Scope isolation on every inventory endpoint:** a user scoped to warehouse/factory A never sees B's stock, ledger, lots, serials or adjustments (404/empty), cannot approve an adjustment outside their scope, and cannot approve their own adjustment — Tasks 6, 7.
4. **Tracking rules:** lot required/forbidden, serial count = quantity, duplicate serials rejected, serial removal only from where it is in stock, expiry derivation — Task 5.
5. **Ledger integrity:** UPDATE/DELETE on the ledger fail at the DB; reconciliation (sum of ledger = balance) reports zero mismatches after any sequence of postings and reversals — Tasks 1, 4, 5.
6. **Tracking flags lock:** changing lot/serial flags on an item that has stock history is rejected (422) — Task 3.

---

### Task 1: Schema, permissions and platform interfaces

**Files:**
- Create: `PMS/pms-backend/src/main/resources/db/migration/V6__inventory_core.sql`
- Modify: `.../platform/scope/LocationDirectory.java`, `.../org/OrgScopeCatalog.java`; Create `.../platform/scope/FactoryDirectory.java`
- Test: `.../infrastructure/InventorySchemaIT.java`

**Interfaces:**
- Produces migration V6 (schema `inv`): `lot`, `serial_unit`, `stock_ledger`, `stock_ledger_serial`, `stock_balance`, `adjustment`, `adjustment_line` per `04` §6 with these specifics: `stock_ledger` columns `id, occurred_at, factory_id, warehouse_id, bin_id NULL, item_id, lot_id NULL, inventory_class, movement_kind, qty_delta, uom, qty_delta_base, source_doc_type, source_doc_id, source_line_id, reverses_ledger_id NULL, command_id NULL, correlation_id NULL, user_id NULL` with `UNIQUE(source_doc_type, source_doc_id, source_line_id, movement_kind)`, `CHECK(qty_delta <> 0)`, and trigger `inv.forbid_ledger_mutation()` before UPDATE/DELETE; `stock_balance(warehouse_id, bin_key, item_id, lot_key, inventory_class, factory_id, bin_id NULL, lot_id NULL, qty_on_hand numeric(18,4) CHECK >= 0, qty_reserved numeric(18,4) default 0 CHECK >= 0, PRIMARY KEY(warehouse_id, bin_key, item_id, lot_key, inventory_class))`; `serial_unit(id, item_id, serial_no, lot_id NULL, status CHECK IN ('IN_STOCK','ADJUSTED_OUT',…reserved names from 04), factory_id, warehouse_id NULL, bin_id NULL, source_doc_type, source_doc_id, UNIQUE(item_id, serial_no))`; `adjustment(id, no UNIQUE, factory_id, warehouse_id, reason, status CHECK IN ('DRAFT','SUBMITTED','APPROVED','POSTED','REJECTED','CANCELLED'), submitted_by, approved_by, decided_at, decision_note, audit cols)` and `adjustment_line(id, adjustment_id→, line_no, item_id, bin_id NULL, lot_no NULL, lot_id NULL, expires_at NULL, manufactured_at NULL, qty_delta, uom, inventory_class default 'RAW', serials text[] NULL, UNIQUE(adjustment_id, line_no))`; permissions `INV_VIEW`, `INV_ADJUST`, `INV_ADJUST_APPROVE` + role grants.
- Produces `FactoryDirectory` (platform.scope): `record FactoryRef(UUID id, String code, String timezone)` and `Optional<FactoryRef> find(UUID factoryId)`; `LocationDirectory` gains `Optional<UUID> warehouseOfBin(UUID binId)`. Both implemented by `OrgScopeCatalog`.

- [ ] **Step 1: Write failing tests** (`InventorySchemaIT`, extends `PostgresIT`, SQL fixtures): UPDATE and DELETE on `inv.stock_ledger` raise; duplicate idempotency key rejected; `qty_delta = 0` rejected; negative `qty_on_hand` rejected; duplicate `(item_id, serial_no)` rejected; `INV_*` permissions exist and `SUPER_ADMIN`/`FACTORY_MANAGER`/`VIEWER` grants are as specified.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=InventorySchemaIT test` in `PMS/pms-backend`. Expected: FAIL.
- [ ] **Step 3: Implement** migration and the two platform interface changes (OrgScopeCatalog queries `org.factory` for code/timezone and `org.bin` for the warehouse).
- [ ] **Step 4: Run** the test plus `MigrationFilesTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add inventory schema and permissions`.

### Task 2: Bins API (org module)

**Files:**
- Modify: `.../org/{OrgService,OrgController,OrgDtos,OrgRepositories}.java`; Create `.../org/Bin.java`
- Test: `.../org/BinApiIT.java`

**Interfaces:**
- Produces: `BinRequest(code, zone?, aisle?, rack?, level?, position?, binType?, capacityNote?)`, `BinResponse(id, warehouseId, code, zone, aisle, rack, level, position, binType, capacityNote, active)`; endpoints `GET /api/v1/warehouses/{id}/bins` (needs `canWarehouse(ORG_VIEW)`, else 404) and `POST /api/v1/warehouses/{id}/bins` (needs `ORG_MANAGE` for the warehouse's factory, 403 if visible but not manageable; unique `(warehouse_id, code)` → 409; audit `BIN_CREATED` with factory id).

- [ ] **Step 1: Write failing tests** (fixture like `OrgScopeIsolationIT`): factory manager lists/creates bins in own warehouse; warehouse-scoped viewer lists bins of that warehouse only and gets 404 for a sibling; duplicate code → 409; viewer create → 403; other factory → 404; audit row written.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=BinApiIT test`. Expected: FAIL.
- [ ] **Step 3: Implement** (same patterns as warehouses).
- [ ] **Step 4: Run** the test and `OrgScopeIsolationIT`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add warehouse bins API`.

### Task 3: Item module public API and tracking-flag lock

**Files:**
- Create: `.../item/{ItemQuery,ItemInfo,ItemUsageChecker}.java` (public), `.../item/ItemQueryService.java`
- Modify: `.../item/ItemService.java`
- Test: `.../item/ItemQueryIT.java`, additions to `ItemApiIT`

**Interfaces:**
- Produces `public record ItemInfo(UUID id, String code, String name, String baseUom, boolean lotTracked, boolean serialTracked, Integer shelfLifeDays, boolean active)`; `public interface ItemQuery { Optional<ItemInfo> find(UUID itemId); boolean isActiveInFactory(UUID itemId, UUID factoryId); }`; `public interface ItemUsageChecker { boolean isUsed(UUID itemId); }`.
- `ItemService.update` rejects (422, "Tracking cannot change after stock movements exist") when `isLotTracked` or `isSerialTracked` differs from the stored value and any `ItemUsageChecker` bean reports the item as used (`List<ItemUsageChecker>` injected, empty list allowed).
- `UomService` becomes `public` with public `convert(...)` and `factor(...)` (already declared public).

- [ ] **Step 1: Write failing tests:** `ItemQueryIT` — `find` maps flags/base UoM/shelf life, unknown id → empty; `isActiveInFactory` true only for an active master with an active `item_factory` row. `ItemApiIT` — with a test `@TestConfiguration` `ItemUsageChecker` bean reporting "used", changing `isLotTracked` → 422 and nothing changes, changing only the name → 200, unchanged flags → 200.
- [ ] **Step 2: Run** `./mvnw -q -Dtest='ItemQueryIT,ItemApiIT' test`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the tests. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): expose item query API and lock tracking after use`.

### Task 4: Posting service — ledger, balances, idempotency, reversal

**Files:**
- Create: `.../com/pms/inventory/{InventoryPostingService,PostingCommand,PostingResult,MovementKind,InventoryClass}.java`, `.../inventory/{StockBalance,LedgerEntry}` access via JDBC (`PostingRepository` package-private)
- Test: `.../inventory/PostingServiceIT.java`

**Interfaces:**
- Produces (all in `com.pms.inventory`, public): `enum MovementKind { ADJUST_IN, ADJUST_OUT, … reserved names }`, `enum InventoryClass { RAW, WIP, FG, REJECTED, SCRAP, PACKAGING, IN_TRANSIT_OUT }`; `record PostingCommand(UUID factoryId, UUID warehouseId, UUID binId, UUID itemId, InventoryClass inventoryClass, MovementKind kind, BigDecimal qty, String uom, LotSpec lot, List<String> serials, String sourceDocType, UUID sourceDocId, String sourceLineId, UUID commandId, UUID correlationId)`; `record LotSpec(String lotNo, UUID lotId, Instant manufacturedAt, Instant expiresAt)` (use `lotId` to reference an existing lot or `lotNo` to find-or-create); `record PostingResult(UUID ledgerId, boolean duplicate, BigDecimal qtyBase, BigDecimal balanceAfter)`.
- Produces `@Service InventoryPostingService`: `PostingResult post(PostingCommand)` (`@Transactional(propagation = MANDATORY)`) and `PostingResult reverse(UUID ledgerId, UUID commandId, String reason)` (MANDATORY; posts the opposite quantity/serials with `reverses_ledger_id`, source key `("REVERSAL", ledgerId, "1", kind-of-reversal)`; reversing twice is idempotent; reversing a reversal is rejected).
- Behaviour per Global Constraints: validates warehouse belongs to factory (`ScopeCatalog.factoryOfWarehouse`) and bin to warehouse (`LocationDirectory.warehouseOfBin`) → 422; item must exist and be active in the factory (`ItemQuery`) → 422; converts quantity to base UoM; inserts the ledger row first with `ON CONFLICT DO NOTHING RETURNING id` (no row ⇒ look up and return the existing entry with `duplicate=true`, touching nothing); positive deltas upsert the balance; negative deltas `UPDATE … WHERE qty_on_hand + ? >= 0` (0 rows ⇒ `BusinessRuleException("Insufficient stock")`).
- `InventoryUsage implements ItemUsageChecker` (`select exists(select 1 from inv.stock_ledger where item_id = ?)`).

- [ ] **Step 1: Write failing tests** (`PostingServiceIT`, fixture: factory, warehouse, bin, items via SQL incl. one plain, one lot-tracked; run inside `TransactionTemplate`): positive post creates ledger + balance (base qty), second identical post returns `duplicate=true` and balances/ledger counts unchanged; same key concurrently from 8 threads → exactly one ledger row and balance = one quantity; withdrawal beyond stock → 422 and no new ledger row; **20 concurrent withdrawals of 1 from a balance of 10 → exactly 10 succeed, balance 0, none negative**; non-base UoM (`CTN`→base `PCS` with item conversion 12) stores `qty_delta_base` correctly; unknown/inactive item, item inactive in factory, bin in another warehouse, warehouse in another factory → 422; zero quantity → 422; `reverse` restores the balance, is idempotent, and a reversal cannot be reversed; calling outside a transaction → `IllegalTransactionStateException`; failure mid-post (insufficient stock after a ledger insert in the same TX) rolls back everything; `InventoryUsage` reports used after the first posting.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=PostingServiceIT test`. Expected: FAIL.
- [ ] **Step 3: Implement.** Use `JdbcTemplate` for the ledger/balance SQL (single statements per step), `Clock` for `occurred_at`, the authenticated principal id (if any) for `user_id`.
- [ ] **Step 4: Run** the test. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add idempotent inventory posting service`.

### Task 5: Lots and serial units

**Files:**
- Modify: `.../inventory/InventoryPostingService.java`; Create `.../inventory/{LotService,SerialService}.java`
- Test: `.../inventory/TrackingRulesIT.java`

**Interfaces:**
- Lot handling inside `post`: `LotSpec.lotId` must exist for the same item (422 otherwise); `lotNo` finds an existing `(item, lot_no)` or creates a lot with `origin='RECEIPT'`, status `AVAILABLE`, `source_doc_*` from the command; expiry derivation per Global Constraints (existing lots keep their stored expiry; a conflicting `expiresAt` for an existing lot is ignored and the stored one wins).
- Serial handling inside `post`: positive postings create `serial_unit` rows (`IN_STOCK`, location set); negative postings require each serial `IN_STOCK` at the command's warehouse/bin and set it to `ADJUSTED_OUT` with location cleared; `inv.stock_ledger_serial` links every serial; `reverse` restores the previous serial states.
- Produces package-private `LotService`/`SerialService` used by posting and by the query layer in Task 6.

- [ ] **Step 1: Write failing tests** (`TrackingRulesIT`): lot-tracked item without lot → 422; plain item with a lot → 422; two posts with the same `lotNo` share one lot row; lot-tracked item with shelf life: new lot with only `manufacturedAt` gets `expiresAt = manufacturedAt + days`, new lot with neither → 422; serial item: serial count ≠ quantity → 422, fractional quantity → 422, duplicate serial inside one command → 422, serial already in stock → 422, removal of a serial not in stock / in another warehouse → 422; successful serial receipt then removal ends with the unit `ADJUSTED_OUT` and ledger-serial links for both movements; reversal of the removal puts the serial back `IN_STOCK`; failed serial posting leaves no lot/serial/ledger rows.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=TrackingRulesIT test`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -q -Dtest='TrackingRulesIT,PostingServiceIT' test`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add lot and serial tracking to inventory posting`.

### Task 6: Stock query API, reconciliation and scope enforcement

**Files:**
- Create: `.../inventory/{StockQueryService,StockController,StockDtos}.java`
- Test: `.../inventory/StockApiIT.java`

**Interfaces:**
- Endpoints (`/api/v1`, `INV_VIEW`): `GET /stock?factoryId=&warehouseId=&binId=&itemId=&lotId=&inventoryClass=` → `List<StockRow(factoryId, warehouseId, binId, itemId, itemCode, itemName, baseUom, lotId, lotNo, expiresAt, inventoryClass, qtyOnHand)>` (rows with qty 0 omitted); `GET /stock/ledger?factoryId=&warehouseId=&itemId=&from=&to=&limit=` (default 100, max 500, newest first) → `List<LedgerRow(id, occurredAt, warehouseId, binId, itemId, itemCode, lotId, lotNo, inventoryClass, movementKind, qtyDelta, uom, qtyDeltaBase, sourceDocType, sourceDocId, reversesLedgerId, serials[])`; `GET /lots?itemId=` and `GET /serials?itemId=&serialNo=&warehouseId=` (scoped); `GET /stock/reconcile?factoryId=` → `List<Mismatch(warehouseId, binId, itemId, lotId, inventoryClass, ledgerQty, balanceQty)>` (empty when consistent; requires `INV_VIEW` for that factory).
- Scope rule: a row is visible when `ctx.can(INV_VIEW, factoryId)` **or** `ctx.warehouseIds(INV_VIEW)` contains its warehouse; filters on ids outside scope return an empty list for lists and 404 for the lot/serial lookups of out-of-scope data.

- [ ] **Step 1: Write failing tests** (post through `InventoryPostingService` in a `TransactionTemplate`, then MockMvc): factory-scoped viewer sees only their factory's rows; warehouse-scoped viewer sees only that warehouse's rows and ledger; org-wide viewer sees all; `warehouseId` of another factory returns empty (not 403); ledger `limit` capped at 500 and ordered newest first; `serials` listed on serial movements; `/lots` and `/serials` scoped; reconcile returns empty after a mix of postings and a reversal, and **returns the mismatch after a deliberately corrupted balance row** (test-only SQL update); a user without `INV_VIEW` → 403.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=StockApiIT test`. Expected: FAIL.
- [ ] **Step 3: Implement** (SQL joins for read models, scope predicates built from `ScopeContext` like `OrgService.listWarehouses`).
- [ ] **Step 4: Run** the test. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add stock, ledger, lot and serial queries with reconciliation`.

### Task 7: Adjustments with four-eyes approval

**Files:**
- Create: `.../inventory/{Adjustment,AdjustmentLine,AdjustmentService,AdjustmentController,AdjustmentDtos,AdjustmentRepositories}.java`
- Test: `.../inventory/AdjustmentApiIT.java`

**Interfaces:**
- DTOs: `AdjustmentRequest(UUID warehouseId, String reason, List<AdjustmentLineRequest> lines)`, `AdjustmentLineRequest(UUID itemId, UUID binId?, String lotNo?, UUID lotId?, Instant manufacturedAt?, Instant expiresAt?, BigDecimal qtyDelta, String uom, InventoryClass inventoryClass?, List<String> serials?)`, `AdjustmentResponse(id, no, factoryId, warehouseId, reason, status, lines[], submittedBy, approvedBy, decidedAt, decisionNote, version)`, `DecisionRequest(String note)`.
- Endpoints (`/api/v1/adjustments`): `POST` (create DRAFT; `INV_ADJUST` for the warehouse; number via `NumberingService` with `FactoryDirectory` zone; ≥ 1 line; reason required), `GET` (scoped list, filter `status`, `warehouseId`), `GET /{id}`, `PUT /{id}` (edit DRAFT only, same validation, creator only), `POST /{id}/submit` (DRAFT→SUBMITTED, creator only), `POST /{id}/approve` and `/reject` (SUBMITTED only; `INV_ADJUST_APPROVE` for the warehouse; **approver ≠ submitter** → 403 "four-eyes"; reject needs a note), `POST /{id}/cancel` (DRAFT/SUBMITTED, creator).
- Approve = status `APPROVED` then immediately posts every line through `InventoryPostingService.post` with `sourceDocType="ADJUSTMENT"`, `sourceDocId=id`, `sourceLineId=lineNo`, kind `ADJUST_IN`/`ADJUST_OUT` by sign, in **one transaction**; any posting failure (e.g. insufficient stock) rolls back the whole approval and the adjustment stays `SUBMITTED` with a 422 explaining the line; success sets `POSTED`, `approved_by`, `decided_at`. Re-approving a POSTED adjustment is a no-op error (409). Audit `ADJUSTMENT_CREATED/SUBMITTED/APPROVED/REJECTED/CANCELLED/POSTED`.
- Visibility: out-of-scope warehouse → 404; visible but lacking the permission → 403.

- [ ] **Step 1: Write failing tests** (`AdjustmentApiIT`): happy path create → submit → approve by a different user posts stock (balance and ledger rows exist, status `POSTED`, number like `ADJ/<factory>/MM/YYYY/0001`); approving own adjustment → 403 and nothing posted; reject with note → `REJECTED`, nothing posted; reject without note → 400; approve an adjustment whose OUT line exceeds stock → 422, status stays `SUBMITTED`, **no partial postings** from earlier lines; approving twice → 409 and balances unchanged; edit after submit → 409; user scoped to another warehouse gets 404 on get/list/approve; `INV_VIEW`-only user cannot create (403); lot-tracked and serial-tracked lines work end to end; empty lines → 400; unknown item/bin → 422; audit rows exist for each transition.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=AdjustmentApiIT test`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the test, then the full backend suite `./mvnw -q test`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add inventory adjustments with four-eyes approval`.

### Task 8: Architecture rules, isolation sweep, ADR-017 and backend docs

**Files:**
- Modify: `.../architecture/StandaloneArchitectureTest.java`, `PMS/pms-backend/README.md`, `docs/architecture/02-architecture.md` (ADR-017), `docs/architecture/04-pms-database-design.md` (§6 notes), `docs/architecture/05-roadmap-and-base-code-plan.md`
- Test: `.../inventory/InventoryIsolationIT.java`

**Interfaces:**
- ArchUnit: `com.pms.inventory..` must not depend on `com.pms.org..`/`com.pms.iam..` nor on non-public item classes (only `ItemQuery`, `ItemInfo`, `ItemUsageChecker`, `UomService`); only `com.pms.inventory..` may reference `inv.*` tables — enforced by a test that greps main sources outside the package for `inv.` SQL; repositories used only from `*Service` classes.
- `InventoryIsolationIT`: one fixture with two factories/warehouses and users `adminOrg`, `mgrA`, `viewerA`, `whViewerA1`, `mgrB`; for **every** inventory endpoint (stock, ledger, lots, serials, reconcile, adjustments list/get/create/submit/approve/reject/cancel) assert the matrix: own scope OK, other scope 404/empty, missing permission 403.
- **ADR-017 (decision recorded in `02` §12): no Postgres row-level security for `inv.*` in this phase.** Reasons: enforcement is already in the service layer with the isolation matrix above and ArchUnit rules; RLS needs per-transaction session variables through the connection pool and complicates Testcontainers/Flyway; revisit before the pilot (Phase 5) with a spike. Trade-off: a bug in a new query could bypass scope — mitigated by the mandatory matrix test for each new endpoint.

- [ ] **Step 1: Write the rules and the isolation test** (mutation-check each rule by temporarily adding a violating class, then remove it).
- [ ] **Step 2: Run** the full backend suite `./mvnw -q test`. Expected: all PASS.
- [ ] **Step 3: Update docs** as listed (ADR-017, roadmap slicing table with pallets moved to 2c, README endpoints).
- [ ] **Step 4: Commit** `test(pms): inventory isolation matrix, architecture rules, ADR-017`.

### Task 9: Web — stock overview and navigation

**Files (under `PMS/pms-web/src/`):** Create `features/inventory/{types,api,hooks}.ts`, `StockPage.tsx`; Modify `lib/navigation.ts`, `App.tsx`; Test `features/inventory/StockPage.test.tsx`, `lib/navigation.test.ts`.

**Interfaces:**
- Types/API mirror Task 6/7 DTOs (`StockRow`, `LedgerRow`, `Adjustment`, …). Navigation: group **Warehouse** gets enabled entries `/warehouse/stock` ("Stock"), `/warehouse/ledger` ("Ledger"), `/warehouse/adjustments` ("Adjustments"), all `permission: "INV_VIEW"` (scoped permission, not org-wide).
- `StockPage`: filters Factory (from `/factories`), Warehouse (loaded for the chosen factory), Item (search select from `/items?q=`), Class; table (item code/name, warehouse, bin, lot + expiry, class, qty on hand + base unit); empty state; a "Reconcile" button (visible with `INV_VIEW`) calling `/stock/reconcile` for the chosen factory and showing "No mismatches" or the list.

- [ ] **Step 1: Write failing tests:** nav shows the three entries with `INV_VIEW` and hides them without; stock rows render with lot/expiry; changing factory reloads warehouses and clears the warehouse filter; filters are passed to the API; empty state; reconcile shows both outcomes.
- [ ] **Step 2: Run** `npm test` in `PMS/pms-web`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test && npm run lint && npm run build`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add stock overview`.

### Task 10: Web — ledger page

**Files:** Create `features/inventory/LedgerPage.tsx`; Test `features/inventory/LedgerPage.test.tsx`.

**Interfaces:** Filters factory/warehouse/item/date range; table newest first with movement kind chips (`ADJUST_IN` green, `ADJUST_OUT` red), signed quantities, serial numbers (expandable), "reversal of" marker; limit selector (100/250/500).

- [ ] **Step 1: Write failing tests:** rows render with signed quantity and kind; serials expand; reversal marker; changing limit/date filters calls the API with them.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test && npm run lint && npm run build`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add stock ledger page`.

### Task 11: Web — adjustments (list, form, actions)

**Files:** Create `features/inventory/{AdjustmentListPage,AdjustmentFormDialog,AdjustmentDetailPage}.tsx`; Modify `App.tsx`; Test `features/inventory/Adjustment*.test.tsx`.

**Interfaces:**
- List: status chips, filters (status, warehouse), "New adjustment" visible when the user holds `INV_ADJUST` anywhere. Form dialog: warehouse (from the user's visible warehouses), reason, dynamic lines (item select, optional bin, lot number, manufactured/expiry dates when the item is lot-tracked, quantity delta (non-zero, signed), unit, serial numbers textarea shown for serial-tracked items, one per line), client-side checks mirroring the backend (non-zero quantity, serial count equals |quantity| and whole number for serial items, lot required for lot-tracked items, lot hidden otherwise). Detail page: lines, status timeline, and actions **Submit / Edit / Cancel** (creator), **Approve / Reject** (`INV_ADJUST_APPROVE`, hidden for the creator's own adjustment, reject requires a note), showing the server's 422 text (e.g. "Insufficient stock") in an alert.

- [ ] **Step 1: Write failing tests:** form validation per rule above; submit payload shape; list filters; detail shows Approve/Reject only for another user with the permission and never for the creator; reject needs a note; a 422 from approve is displayed and the page keeps showing `SUBMITTED`; Edit only in DRAFT.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test && npm run lint && npm run build`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add inventory adjustments`.

### Task 12: Web — bins in the factory page

**Files:** Create `features/org/BinsDialog.tsx`; Modify `features/org/{api.ts,hooks.ts,FactoryDetailPage.tsx}`; Test `features/org/BinsDialog.test.tsx`.

**Interfaces:** Each warehouse row gets a "Bins" button opening a dialog that lists bins (code, zone/aisle/rack/level/position, type) and, with `ORG_MANAGE`, a create form (code required ≤ 40 chars; other fields optional).

- [ ] **Step 1: Write failing tests:** dialog lists bins; create calls `api.createBin(warehouseId, input)` with trimmed values; code required; manage controls hidden without `ORG_MANAGE`; 409 shows the server message.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test && npm run lint && npm run build`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add warehouse bins dialog`.

### Task 13: Documentation and verification

- [ ] **Step 1: Update** `PMS/pms-web/README.md`, `PMS/README.md`, `docs/architecture/05-roadmap-and-base-code-plan.md` (2b complete with test counts).
- [ ] **Step 2: Full verification:** backend `./mvnw -q test` (all `*Test` + `*IT`), web `npm test && npm run lint && npm run build`, `git diff --stat <base> -- SMS` empty, `grep -rE "com\.sms|sms-web" PMS --include=*.java --include=*.ts --include=*.tsx` only matches the ArchUnit test.
- [ ] **Step 3: Commit** `docs(pms): mark phase 2b complete`.

---

## Self-review notes

- **Spec coverage:** `04` §6 tables for lot, serial, ledger, ledger-serial, balance, adjustment are in V6; pallets, putaway, transfer, count, shipment, reservation are deliberately later slices. Roadmap Phase 2 items covered here: ledger/balance/posting with idempotency, lots, serial units, bins, adjustments with approval, RLS decision. "Ledger reconciles to balances" exit criterion is testable via `/stock/reconcile`.
- **Type consistency:** `PostingCommand`, `LotSpec`, `PostingResult`, `InventoryClass`, `MovementKind` are defined in Task 4 and reused in Tasks 5–7; `ItemQuery/ItemInfo/ItemUsageChecker` in Task 3 and consumed by Tasks 4–5; web types mirror DTO names.
- **Risks:** concurrency tests (Task 4) need real Postgres row locking — they run on Testcontainers; the unique-key + conditional-update design avoids deadlocks because each posting touches one balance row per line, and adjustments post lines in a deterministic order (by line number). Four-eyes requires two test users per scenario.
- **Open choices left to the implementer:** JDBC vs JPA for the ledger (plan prescribes JDBC for the hot path), exact DTO field ordering.
