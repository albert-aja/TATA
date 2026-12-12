# PMS Phase 2c-1 — Procurement Lite & Goods Receiving Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Buy and receive material: suppliers, purchase orders with approval, and goods receipts that post `RECEIPT` movements into inventory (lots and serials captured at the dock), with PO received-quantity tracking — plus the web pages to run it.

**Architecture:** New backend module `com.pms.procurement` (schema `proc`). It owns its tables and calls inventory **only** through the public `InventoryPostingService` (`post` / `validate`) and items through `ItemQuery`; `inventory` never depends on `procurement`. Receipt posting, PO progress and audit happen in one transaction. Same scope/permission model as 2b (per-warehouse scope for receipts, per-factory for POs).

**Tech Stack:** Same as 2b (Java 21, Spring Boot 4.1.1, Flyway, Testcontainers, ArchUnit; React 19, MUI 9, TanStack Query, zod, Vitest).

**Spec:** `docs/architecture/04-pms-database-design.md` §7 (procurement) and §6 (inventory, "Phase 2b decisions"), `02-architecture.md` §9 + ADR-008/011/017, `05-roadmap-and-base-code-plan.md` Phase 2. Predecessors: Phase 1, 2a, 2b (merged to `main`).

## Slicing update (Phase 2c is split — it is too big for one reviewable slice)

| Slice | Content |
|---|---|
| 2b | Inventory core — **done** |
| **2c-1 (this plan)** | Suppliers, purchase orders (approval), goods receipt → `RECEIPT` posting, PO progress, web pages |
| 2c-2 | Pallets (SSCC), putaway tasks, label print log |
| 2c-3 | Internal transfer (shipment-based, in-transit class), stock count sessions |
| 2d | `pms-mobile` v0 |

Not in 2c-1 (deliberate): incoming QC hold / `QUARANTINE` lot status (Phase 4), supplier lot number on the lot, prices/tax/invoices/payment (no valuation yet), reversing a posted receipt (correct with an adjustment), pallets on receipt lines (2c-2), PO "SENT" status and e-mailing POs.

## Global Constraints

- Phase 1/2a/2b constraints still apply (no `com.sms`, `*Test`/`*IT`, out-of-scope → 404, missing permission → 403, global actions need ORG-wide permission, audit in the same transaction, gate commits on test results, Docker for DB tests). Next Flyway version: **`V8`**.
- Permissions (new, seeded in `V8`; `SUPER_ADMIN` granted explicitly): `PROC_VIEW`, `PROC_MANAGE` (suppliers org-wide; create/edit/submit/cancel POs), `PROC_APPROVE` (approve/reject POs), `INV_RECEIVE` (create/post/cancel goods receipts). `FACTORY_MANAGER`: all four; `VIEWER`: `PROC_VIEW`. POs are scoped by **factory**; receipts by **warehouse** (`canWarehouse`).
- Document numbers: `PO` and `GRN` via `NumberingService.next(factoryId, factoryCode, docType, factoryZone)`.
- PO lifecycle: `DRAFT → SUBMITTED → APPROVED → PARTIAL → CLOSED`, plus `REJECTED`, `CANCELLED`. Approver ≠ submitter (four-eyes, as adjustments). Only the creator edits/submits/cancels a DRAFT; cancel allowed in DRAFT/SUBMITTED/APPROVED (APPROVED only while nothing is received).
- Goods receipt lifecycle: `DRAFT → POSTED` or `CANCELLED`. **No four-eyes** on receipts (operational); the poster is recorded. Posting is atomic and idempotent per receipt (ledger key `("GOODS_RECEIPT", receiptId, lineNo, RECEIPT)`).
- Receipt against a PO: PO must be `APPROVED` or `PARTIAL`, same factory as the warehouse, supplier taken from the PO; every line's item must be on the PO; received quantity (in the PO line's UoM, converted via `UomService`) may **never exceed the ordered quantity** (no tolerance in this slice) — checked at save and again under a row lock at post. Receipts without a PO are allowed (supplier required, any item active in the factory).
- Posting a line: `InventoryPostingService.post` with `MovementKind.RECEIPT`, class `RAW` (or `PACKAGING` if chosen), lot/serial/bin/expiry exactly as in adjustments; the same dry `validate(...)` runs when a receipt is **saved and before posting** (lesson from 2b: invalid documents must not sit waiting for the final step). Lines are posted in the global balance-key order (`AdjustmentService.postingOrder` pattern) to avoid deadlocks.
- PO progress: `received_qty` per PO line is maintained in the **line's UoM** and updated in the posting transaction; PO becomes `PARTIAL` after the first receipt and `CLOSED` automatically when every line is fully received; a user may also close a `PARTIAL` PO manually (`PROC_MANAGE`), which stops further receipts.
- Suppliers are global masters (`code` unique, `active` flag); inactive suppliers cannot get new POs/receipts; suppliers with documents cannot be deleted (no delete endpoint — deactivate only).
- **Idempotency-Key (user rule, ADR-018 / 04 §1 item 5):** every POST that creates a document or changes stock accepts a client-generated UUID in the `Idempotency-Key` header, stored on the row (`command_id`, unique). A repeat returns the original result with `duplicate = true` (200) and changes nothing; the same key with a different request/owner is 409. Stock-affecting endpoints (`POST /goods-receipts/{id}/post`, stored as `post_command_id`) **require** the key (400 without it). Draft creation (`POST /purchase-orders`, `POST /goods-receipts`) may omit it from the web. Exempt: queries, supplier master data and PO state transitions (no new document, no stock). `POST /adjustments` is **not** retrofitted in this slice. Concurrent requests with one key are serialized with a transaction-scoped advisory lock. A test per endpoint proves "same key twice = one document / one posting".
- Web: same rules as before (UI only hides; English copy; `sx`, no Stack system props; `en-US` number formatting; wait for dialog close in tests).

## Review Focus

1. **Double posting / over-receipt:** posting the same receipt twice (including concurrently) changes stock and PO progress exactly once; two receipts racing for the last open quantity of a PO line cannot together exceed the ordered quantity — Task 4, 5.
2. **Atomicity:** a receipt where line 3 fails (tracking, scope, quantity) leaves **no** ledger, balance, lot, serial or PO-progress change from lines 1–2 — Task 4.
3. **Scope isolation:** a user scoped to factory/warehouse A never sees or acts on B's POs/receipts (404), cannot approve outside scope, cannot approve their own submitted PO, cannot post into a warehouse where they lack `INV_RECEIVE`; ids in bodies (`warehouseId`, `poId`, `poLineId`, `binId`, `itemId`, `supplierId`) cannot reference another factory's data — Task 5.
4. **PO/receipt consistency:** receipt lines cannot name an item not on the PO or a PO line of another PO; UoM conversion of received vs ordered quantity is exact; cancelled/closed/unapproved POs reject receipts — Task 4.
5. **Ledger ties to the document:** after any sequence of receipts, `GET /stock/reconcile` is clean and PO `received_qty` equals the base-converted sum of its posted receipt lines — Task 5.
6. **Dependency direction:** `inventory` and `item` never import `procurement`; `procurement` never reads/writes `inv.*` tables directly — Task 5 (ArchUnit + source-grep like `InventoryOwnershipTest`).

---

### Task 1: Schema and permissions

**Files:**
- Create: `PMS/pms-backend/src/main/resources/db/migration/V8__procurement.sql`
- Test: `PMS/pms-backend/src/test/java/com/pms/infrastructure/ProcurementSchemaIT.java`

**Interfaces:**
- Produces schema `proc`: `supplier(id, code UNIQUE ≤30, name, contact, payment_terms NULL, active, +audit/version columns)`, `purchase_order(id, no UNIQUE, factory_id, supplier_id→, status, currency NULL, expected_date NULL, note NULL, created_by, submitted_by NULL, approved_by NULL, decided_at NULL, decision_note NULL, +audit/version)`, `purchase_order_line(id, po_id→, line_no, item_id, qty numeric(18,4) > 0, uom, received_qty numeric(18,4) ≥ 0 default 0, UNIQUE(po_id, line_no))`, `goods_receipt(id, no UNIQUE, factory_id, warehouse_id, po_id NULL→, supplier_id→, status, delivery_note_no NULL, created_by, posted_by NULL, posted_at NULL, +audit/version)`, `goods_receipt_line(id, receipt_id→, line_no, po_line_id NULL→, item_id, bin_id NULL, lot_no NULL, manufactured_at NULL, expires_at NULL, qty numeric(18,4) ≠ 0 → must be > 0, uom, inventory_class, serials text[] NULL, UNIQUE(receipt_id, line_no))`. CHECKs on status values and `qty > 0`. The 4 permissions + role grants. Mirror the style of `V6__inventory_core.sql` (read it first).
- Consumes: `org.factory`, `org.warehouse`, `org.bin`, `item.item`.

- [ ] **Step 1: Write `ProcurementSchemaIT`** — tests: tables exist; `supplier.code` unique; `qty <= 0` rejected on PO line and receipt line; `received_qty < 0` rejected; invalid status rejected; permissions exist and `SUPER_ADMIN`/`FACTORY_MANAGER`/`VIEWER` hold exactly the sets above.
- [ ] **Step 2: Run, expect FAIL** (`./mvnw -q -Dtest=ProcurementSchemaIT test`).
- [ ] **Step 3: Write `V8__procurement.sql`.**
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** `feat(pms): add procurement schema`.

### Task 2: Suppliers API

**Files:**
- Create: `.../procurement/{Supplier, SupplierRepository, SupplierDtos, SupplierService, SupplierController}.java`
- Test: `.../procurement/SupplierApiIT.java`

**Interfaces:**
- Produces `GET /api/v1/suppliers?active=` (any user with `PROC_VIEW` anywhere), `GET /api/v1/suppliers/{id}`, `POST /api/v1/suppliers` and `PUT /api/v1/suppliers/{id}` (org-wide `PROC_MANAGE`, `@Version` → stale 409), `POST /api/v1/suppliers/{id}/deactivate|activate`. Request `{code, name, contact?, paymentTerms?}`; code upper-cased, unique (409 with message). Audit `SUPPLIER_CREATED/UPDATED/DEACTIVATED`.
- Package-private service, same patterns as `item` module services; `SupplierQuery` public interface (`Optional<SupplierInfo> find(UUID)`, `record SupplierInfo(UUID id, String code, String name, boolean active)`) for Task 3/4.

- [ ] **Step 1: Write `SupplierApiIT`** — list/filter; create (201) and duplicate code (409); no permission → 403; factory-scoped manager without ORG-wide `PROC_MANAGE` → 403 on create but 200 on list; stale version → 409; deactivate/activate; audit rows written.
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement** entity/repo/service/controller/query.
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** `feat(pms): add suppliers`.

### Task 3: Purchase orders

**Files:**
- Create: `.../procurement/{PurchaseOrder, PurchaseOrderStatus, PurchaseOrderRepository, PoDtos, PurchaseOrderService, PurchaseOrderController}.java`
- Test: `.../procurement/PurchaseOrderApiIT.java`

**Interfaces:**
- Produces `GET /api/v1/purchase-orders?status=&factoryId=&supplierId=` (scope-filtered, newest first, `limit` default 200), `GET /{id}` (with lines incl. `receivedQty`, item code), `POST` (`{factoryId, supplierId, expectedDate?, currency?, note?, lines:[{itemId, qty, uom}]}` ≥1 line), `PUT /{id}` (DRAFT, creator), actions `POST /{id}/submit|approve|reject|cancel|close` (`reject` needs a note). `PROC_MANAGE` for create/edit/submit/cancel/close, `PROC_APPROVE` for approve/reject (scope = factory). Validation at save: supplier active, items active in the factory, UoM converts to the item base (`UomService`), qty > 0, field lengths (`@Size`).
- Lock rules: approve/reject/cancel/close load with `findById` + `@Version` optimistic lock; `close` only from `PARTIAL`; `cancel` from APPROVED only while all `received_qty = 0`.
- Number `PO` per factory. Audit every transition.
- Consumes: `ItemQuery`, `SupplierQuery`, `UomService`, `NumberingService`, `ScopeGuard`/`ScopeContext`.
- Produces for Task 4 (package-private): `PurchaseOrderService.lockLinesForReceipt(UUID poId)` (select … for update, returns lines with ordered/received base-convertible values) and `applyReceived(UUID poLineId, BigDecimal qtyInLineUom)`; status recalculation `PARTIAL/CLOSED`.

- [ ] **Step 1: Write `PurchaseOrderApiIT`** — happy path DRAFT→SUBMITTED→APPROVED; four-eyes (submitter approving → 403; different approver OK); creator-only edit/submit/cancel (403 for others); edit rejected after submit (409); invalid lines (inactive supplier, item not active in factory, bad UoM, zero qty, empty lines) → 422/400; reject needs note; out-of-scope factory → 404, in scope without permission → 403; cancel of APPROVED blocked once something is received (use SQL to set `received_qty`); concurrent double approve → one wins, other 409.
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** `feat(pms): add purchase orders`.

### Task 4: Goods receipts with posting

**Files:**
- Create: `.../procurement/{GoodsReceipt, GoodsReceiptStatus, GoodsReceiptRepository, ReceiptDtos, GoodsReceiptService, GoodsReceiptController}.java`
- Test: `.../procurement/GoodsReceiptApiIT.java`

**Interfaces:**
- Produces `GET /api/v1/goods-receipts?status=&warehouseId=&poId=`, `GET /{id}`, `POST` (`{warehouseId, poId?, supplierId? (required without PO), deliveryNoteNo?, lines:[{poLineId?, itemId, binId?, qty, uom, lotNo?, manufacturedAt?, expiresAt?, inventoryClass? (RAW|PACKAGING, default RAW), serials?[]}]}`), `PUT /{id}` (DRAFT, creator), `POST /{id}/post`, `POST /{id}/cancel` (DRAFT, creator). Requires `INV_RECEIVE` on the warehouse.
- `post`: re-validate everything (PO status, over-receipt under `lockLinesForReceipt`, each line via `InventoryPostingService.validate`), sort lines by balance key, call `InventoryPostingService.post` (`MovementKind.RECEIPT`, `sourceDocType "GOODS_RECEIPT"`, `sourceDocId` = receipt id, `sourceLineId` = line number, `commandId` null), then `applyReceived` per PO line and PO status recalculation, then mark `POSTED` with `posted_by/at`; audit `GOODS_RECEIPT_POSTED`. Errors name the line (`"Line 3: …"`) like adjustments. Posting a non-DRAFT receipt → 409.
- Save-time validation mirrors posting (dry run) including over-receipt against the PO's currently open quantity.

- [ ] **Step 1: Write `GoodsReceiptApiIT`** — (a) receipt with PO posts RECEIPT rows, creates lot and serial units, balance and `received_qty` correct, PO → PARTIAL then CLOSED when complete; UoM conversion case (order in CTN, receive in PCS); (b) over-receipt rejected at save and at post; (c) atomicity: line 3 invalid at post time (make it invalid after save via SQL, e.g. deactivate item for factory) → nothing from lines 1–2 persisted, receipt still DRAFT; (d) double post → 409 and stock unchanged; (e) item not on PO / poLineId of another PO / PO not APPROVED / cancelled PO → 422; (f) receipt without PO needs supplier and active supplier; (g) tracked items: lot required, serial count = qty, expiry derivation (reuse item fixtures from `AdjustmentApiIT`); (h) creator-only edit/cancel; (i) concurrency: two threads posting two different receipts against the last open quantity → exactly one succeeds.
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** `feat(pms): add goods receipts`.

### Task 5: Isolation, ledger tie-out and architecture rules

**Files:**
- Test: `.../procurement/ProcurementIsolationIT.java`, `.../procurement/ReceiptReconciliationIT.java`, extend `.../architecture/StandaloneArchitectureTest.java`, add `.../procurement/ProcurementOwnershipTest.java`
- Modify only if tests expose defects.

- [ ] **Step 1: Write the tests** — isolation matrix like `InventoryIsolationIT` (factory A vs B users, warehouse-scoped user, no-permission user) across suppliers (list visible to any `PROC_VIEW`), POs (list/get/approve/cancel), receipts (list/get/create/post), including foreign ids in bodies; reconciliation: after a random-ish sequence of receipts, `/stock/reconcile` is empty and PO `received_qty` equals the base-converted posted sum; ArchUnit: no class in `com.pms.inventory`/`com.pms.item` depends on `com.pms.procurement`; `ProcurementOwnershipTest` greps procurement sources for `inv.` table names and `InventoryPostingService`-bypassing SQL (must find none).
- [ ] **Step 2: Run, expect failures only where behaviour is missing; fix with TDD, mutation-check the isolation and ownership tests (break the rule, see RED, restore).**
- [ ] **Step 3: Run the full backend suite** (`./mvnw -q test`, all green).
- [ ] **Step 4: Commit** `test(pms): procurement isolation and tie-out`.

### Task 6: Web — API layer and suppliers page

**Files:**
- Create: `PMS/pms-web/src/features/procurement/{types,api,hooks}.ts`, `SupplierListPage.tsx`, `SupplierFormDialog.tsx` + tests
- Modify: nav (`Procurement` group: Suppliers, Purchase orders, Goods receipts; permission `PROC_VIEW`), `App.tsx` routes

- [ ] **Step 1: Write failing tests** — list renders and filters active/inactive; "New supplier" only with org-wide `PROC_MANAGE`; form validation (code required ≤30, name required), duplicate code shows server message; deactivate/activate.
- [ ] **Step 2: Run, expect FAIL.** **Step 3: Implement.** **Step 4: `npm test && npm run lint && npm run build`, all pass.** **Step 5: Commit** `feat(pms-web): add suppliers`.

### Task 7: Web — purchase orders

**Files:**
- Create: `.../procurement/PoListPage.tsx`, `PoFormDialog.tsx`, `PoDetailPage.tsx` + tests

- [ ] **Step 1: Write failing tests** — list with status/supplier filters and links; form (factory, supplier, lines with item/qty/uom, validation messages, server 422 shown); detail shows lines with ordered/received, buttons gated exactly like the backend (Submit/Edit/Cancel creator on DRAFT; Approve/Reject only `PROC_APPROVE` and not the submitter; Close on PARTIAL with `PROC_MANAGE`; "Receive" button → `/procurement/receipts/new?poId=` for APPROVED/PARTIAL with `INV_RECEIVE`); reject requires note; failed action keeps the dialog open and shows the server message.
- [ ] **Step 2–4:** fail → implement → `npm test && npm run lint && npm run build`. **Step 5: Commit** `feat(pms-web): add purchase orders`.

### Task 8: Web — goods receipts

**Files:**
- Create: `.../procurement/ReceiptListPage.tsx`, `ReceiptFormPage.tsx`, `ReceiptDetailPage.tsx` + tests

- [ ] **Step 1: Write failing tests** — form prefilled from a PO (`?poId=`): lines from the PO's open quantities, per-line bin/lot/expiry/serial inputs shown by item tracking (same rules/messages as the adjustment dialog; **serial count compared with the base quantity**, not the entered quantity), warehouse list limited to warehouses where the user holds `INV_RECEIVE`; over-receipt message from the server; detail with Post / Cancel (creator, DRAFT), post failure keeps the page and shows the line-prefixed message; posted receipt read-only with links to ledger.
- [ ] **Step 2–4:** fail → implement → full web checks. **Step 5: Commit** `feat(pms-web): add goods receipts`.

### Task 9: Docs and verification

- [ ] Update `docs/architecture/04-pms-database-design.md` §7 ("Phase 2c-1 decisions"), `05-roadmap-and-base-code-plan.md` (2c-1 done, 2c-2/2c-3 pending, counts), `PMS/README.md`, `PMS/pms-web/README.md`.
- [ ] Verify: backend `./mvnw -q test`; web `npm test && npm run lint && npm run build`; `git diff --stat main -- SMS` empty; `grep -rEln "com\.sms|sms-web" PMS` only the ArchUnit test.
- [ ] Commit `docs(pms): mark phase 2c-1 complete`.

---

## Final review (executing-plans)

After Task 9: `review-package` on the branch, one fresh opus reviewer with the Review Focus above and the ledger rulings, then ONE fix pass (each fix RED→GREEN, full suite), minors to the ledger, workspace removal, report "Rulings I made" / "Deferred minors", ask whether to merge.
