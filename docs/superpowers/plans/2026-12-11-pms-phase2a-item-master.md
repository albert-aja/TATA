# PMS Phase 2a — Item Master Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Organization-wide item master for PMS — units of measure and conversions, item categories, items with per-item serial/lot tracking configuration, and per-factory activation — with backend APIs and `pms-web` pages.

**Architecture:** New backend module `com.pms.item` (schema `item`, own tables, services, controllers) alongside `org`/`iam`; it depends only on `platform` (scope guard, audit, errors, `LocationDirectory`/`ScopeCatalog`), never on `org` or `iam` classes. Items are **global masters**; stock and activation are factory-scoped (a shared master never implies shared stock). Web pages extend the existing `pms-web` shell.

**Tech Stack:** Same as Phase 1 (Java 21, Spring Boot 4.1.1, Flyway, Testcontainers, ArchUnit; React 19, MUI 9, TanStack Query, zod, Vitest).

**Spec:** `docs/architecture/04-pms-database-design.md` §4 (item master) and §6 tracking notes, `02-architecture.md` §9 (permissions/scope), `03-integration-contracts.md` §4.5 (serial/lot/pallet are different things), `05-roadmap-and-base-code-plan.md` Phase 2. Predecessors: Phase 1 plans (merged).

## Slicing of Phase 2 (this plan is slice 2a)

| Slice | Content |
|---|---|
| **2a (this plan)** | Item master: UoM + conversions, categories, items + tracking config, per-factory activation, web pages |
| 2b | Inventory core: bins, lots, serial units, pallets (SSCC), append-only ledger + balances + idempotent posting service, adjustments with approval, RLS decision |
| 2c | Procurement lite (supplier, PO, goods receipt), putaway, internal transfer, stock count, web pages, label printing |
| 2d | `pms-mobile` v0 (Flutter): login, scan, receive, putaway, transfer, count, offline queue |

## Global Constraints

- All Phase 1 constraints still apply: no `com.sms` dependency, tests `*Test`/`*IT`, out-of-scope data → 404, global/admin actions need the permission with **ORG scope**, audit rows in the same transaction, `*IT` run in the default test phase, Docker needed for DB tests, Flyway next version is `V5`.
- New permissions: `ITEM_VIEW` (see the master; any scope is enough because masters are global) and `ITEM_MANAGE` (create/edit masters = **ORG scope**; activate/configure an item **in a factory** = that factory's scope). Seed: `SUPER_ADMIN` gets both; `FACTORY_MANAGER` and `VIEWER` get `ITEM_VIEW`. (`SUPER_ADMIN` was seeded from a cross join in V2, so the new migration must grant it explicitly.)
- Item `code`: 1–40 chars, normalised to **upper case**, pattern `[A-Z0-9][A-Z0-9._-]*`, unique case-insensitively, **immutable**. `kind` and `baseUom` are **immutable** after creation. Tracking flags (`isLotTracked`, `isSerialTracked`) are editable in this slice; they become immutable once an item has any ledger entry (enforced in slice 2b — note it in `04` when 2b lands).
- Quantities/factors use `BigDecimal` (`numeric(18,6)` for conversion factors); never floating point.
- Item `kind` ∈ `RAW_MATERIAL, PACKAGING, SEMI_FINISHED, FINISHED_GOOD, CONSUMABLE, BY_PRODUCT`; item `status` ∈ `ACTIVE, INACTIVE`.
- UoM dimension ∈ `COUNT, MASS, LENGTH, VOLUME, PACK`.
- GTIN (optional): digits only, length 8/12/13/14, valid GS1 check digit.
- `shelf_life_days` (optional, > 0) requires `is_lot_tracked = true` (expiry is per lot).
- Optimistic locking on item update: request carries `version`; stale → 409.
- Web: same rules as Phase 1 (UI only hides; backend authorises; English copy; `sx` instead of Stack system props).

## Review Focus

1. **Global master vs scoped activation:** a user with `ITEM_MANAGE` only at factory A cannot create/edit items and cannot activate or even see activation rows for factory B (404); a user with only `ITEM_VIEW` sees the master but nothing at factories outside their scope — Tasks 3, 4.
2. **Lost updates:** an update with a stale `version` returns 409 and changes nothing — Task 3.
3. **Code identity:** `abc-1` and `ABC-1` are the same item (409 on the second); lower-case input is stored upper-case; code/kind/baseUom cannot be changed by update — Task 3.
4. **Conversion correctness:** exact `BigDecimal` arithmetic (G→KG gives `0.001` exactly), inverse lookups work, item-specific conversions override global ones, global conversions across different dimensions are rejected, zero/negative factors and duplicate pairs are rejected — Task 1.
5. **Cross-field rules:** default warehouse must belong to the same factory; shelf life requires lot tracking; GTIN check digit; deactivated items cannot be newly activated in a factory — Tasks 3, 4.

---

### Task 1: Schema, UoM and conversions

**Files:**
- Create: `PMS/pms-backend/src/main/resources/db/migration/V5__item_master.sql`
- Create: `.../com/pms/item/{Uom,UomConversion,UomRepositories,UomService,UomController,UomDtos}.java`
- Test: `.../com/pms/item/UomConversionServiceIT.java`, `.../com/pms/item/UomApiIT.java`

**Interfaces:**
- Produces migration V5 (schema `item`): `item.uom(code PK varchar(10), name, dimension CHECK)`, `item.uom_conversion(id uuid PK, item_id uuid NULL, from_uom →uom, to_uom →uom, factor numeric(18,6) CHECK > 0, audit cols, UNIQUE(coalesce(item_id,'0000…'), from_uom, to_uom), CHECK from_uom <> to_uom)`, `item.category(id, code UNIQUE(upper), name, parent_id NULL → category, active, audit cols)`, `item.item(...)` and `item.item_factory(...)` exactly as `04-pms-database-design.md` §4 (with `code` stored upper-case, `UNIQUE(upper(code))`, `item_id`→`item.item` FKs; `item_factory(item_id, factory_id, active, default_warehouse_id NULL, reorder_point numeric(18,4) NULL, safety_stock numeric(18,4) NULL, UNIQUE(item_id, factory_id))`; `factory_id`/`default_warehouse_id` are plain uuid columns without FK to `org`), seed UoMs (`PCS,SET,BOX,CTN,PLT,ROLL,SHEET`→COUNT/PACK; `KG,G`→MASS; `M,CM`→LENGTH; `L,ML`→VOLUME) and global conversions (`KG→G 1000`, `M→CM 100`, `L→ML 1000`), and permissions `ITEM_VIEW`, `ITEM_MANAGE` with role grants per Global Constraints.
- Produces: `@Service UomService` — `List<UomResponse> listUoms()`, `UomResponse createUom(UomRequest)` (ORG-wide `ITEM_MANAGE`), `List<ConversionResponse> listConversions(UUID itemIdOrNull)`, `ConversionResponse createConversion(ConversionRequest)` (global needs same dimension; item-specific may cross dimensions; ORG-wide `ITEM_MANAGE`), and `BigDecimal factor(UUID itemId, String from, String to)` which resolves in this order: same unit → `1`; item-specific direct; item-specific inverse (`1/factor`, scale 6, `HALF_UP`); global direct; global inverse; otherwise `BusinessRuleException` (422). No multi-hop chains (YAGNI).
- Endpoints (`/api/v1`): `GET /uoms`, `POST /uoms`, `GET /uom-conversions?itemId=`, `POST /uom-conversions` (body `{itemId?, fromUom, toUom, factor}`), all `ITEM_VIEW` for reads.

- [ ] **Step 1: Write failing tests.** `UomConversionServiceIT`: `factor(null,"KG","G")` = `1000`; `factor(null,"G","KG")` = `0.001000` (compare with `compareTo`); same unit → `1`; item-specific `CTN→PCS 12` for item X resolves for X, inverse `PCS→CTN` = `0.083333`, and fails (422) for another item Y; an item-specific `KG→G 999` overrides the global one for that item only; unknown pair → 422. `UomApiIT` (MockMvc, tokens via `TestUsers`): create global conversion `KG→L` → 422 (different dimension); factor `0` and `-1` → 400/422; duplicate pair → 409; unknown UoM → 404; ORG-scope manager creates a UoM → 201; a factory-scoped `ITEM_MANAGE` user → 403; viewer reads `/uoms` → 200.
- [ ] **Step 2: Run** `./mvnw -q -Dtest='Uom*' test` in `PMS/pms-backend`. Expected: FAIL.
- [ ] **Step 3: Implement** migration, entities (extend `BaseEntity` except `Uom` which is keyed by code), services and controllers per the interface block; admin check uses `ScopeGuard.orgWide("ITEM_MANAGE")`; audit `UOM_CREATED`, `CONVERSION_CREATED`.
- [ ] **Step 4: Run** the tests. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add item schema, units of measure and conversions`.

### Task 2: Item categories

**Files:**
- Create: `.../com/pms/item/{Category,CategoryService,CategoryController,CategoryDtos}.java` (+ repository in `ItemRepositories.java`)
- Test: `.../com/pms/item/CategoryApiIT.java`

**Interfaces:**
- Produces endpoints: `GET /api/v1/item-categories` → flat list `CategoryResponse(id, code, name, parentId, active)` ordered by code; `POST /api/v1/item-categories` (`CategoryRequest(code, name, parentId?)`, ORG-wide `ITEM_MANAGE`, audit `CATEGORY_CREATED`); `PUT /api/v1/item-categories/{id}` (name, parentId, active; code immutable; optimistic `version`).
- Rules: code normalised upper-case, unique case-insensitively (409); parent must exist (404); a category cannot be its own ancestor (reject cycles with 422); cannot deactivate a category that still has active children (422).

- [ ] **Step 1: Write failing tests:** create root and child; duplicate code differing only by case → 409; unknown parent → 404; setting a parent to one of its own descendants → 422; deactivating a parent with an active child → 422; update with stale `version` → 409; non-ORG-wide manager → 403.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=CategoryApiIT test`. Expected: FAIL.
- [ ] **Step 3: Implement** (cycle check walks parent ids up to the root, bounded by category count).
- [ ] **Step 4: Run** the test. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add item categories`.

### Task 3: Items

**Files:**
- Create: `.../com/pms/item/{Item,ItemKind,ItemStatus,ItemService,ItemController,ItemDtos,Gtin}.java`
- Test: `.../com/pms/item/GtinTest.java`, `.../com/pms/item/ItemApiIT.java`

**Interfaces:**
- Produces: `Gtin.isValid(String): boolean` (digits only, length 8/12/13/14, GS1 mod-10 check digit).
- Produces DTOs: `ItemRequest(code, name, kind, categoryId?, baseUom, isLotTracked, isSerialTracked, lotPolicy?: Map<String,Object>, serialPolicy?: Map<String,Object>, shelfLifeDays?, gtin?, isPurchased, isManufactured, isSoldExternally, standardCost?: BigDecimal, attributes?: Map<String,Object>)`, `ItemUpdateRequest` (same fields minus `code`, `kind`, `baseUom`, plus `long version`), `ItemResponse` (all fields + `id`, `status`, `version`).
- Endpoints (`/api/v1`): `GET /items?kind=&q=&status=` (`ITEM_VIEW`; `q` matches code or name case-insensitively), `GET /items/{id}`, `POST /items` (201, ORG-wide `ITEM_MANAGE`, audit `ITEM_CREATED`), `PUT /items/{id}` (ORG-wide, audit `ITEM_UPDATED` with before/after), `POST /items/{id}/deactivate|activate` (ORG-wide, audit).
- Rules: see Global Constraints (code normalisation/pattern/uniqueness/immutability, kind & baseUom immutable, shelf life ⇒ lot tracked, GTIN valid, baseUom and category must exist → 404, `standardCost >= 0`). Update with stale `version` → 409 and no change.

- [ ] **Step 1: Write failing tests.** `GtinTest`: valid `4006381333931` (EAN-13), valid 8-digit `96385074`, invalid check digit, letters, wrong lengths, null/blank handled by caller. `ItemApiIT`: create with lower-case code is stored upper-case and echoed; `abc-1` then `ABC-1` → 409; invalid code characters → 400; unknown baseUom → 404; shelf life without lot tracking → 422; bad GTIN → 422; list filters by `kind` and `q`; update changes name/flags but a body that tries to change `code`/`kind`/`baseUom` leaves them unchanged (those fields are not in `ItemUpdateRequest`); stale `version` → 409 and name unchanged; deactivate/activate toggles status; a factory-scoped `ITEM_MANAGE` user gets 403 on create/update; a viewer-only user can read.
- [ ] **Step 2: Run** `./mvnw -q -Dtest='GtinTest,ItemApiIT' test`. Expected: FAIL.
- [ ] **Step 3: Implement.** JSON columns via `?::jsonb` in a small JDBC helper or JPA `@JdbcTypeCode(SqlTypes.JSON)` — choose the one that passes the tests with the least code.
- [ ] **Step 4: Run** the tests, then the full backend suite `./mvnw -q test`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add item master with tracking configuration`.

### Task 4: Per-factory activation

**Files:**
- Create: `.../com/pms/item/{ItemFactory,ItemFactoryService,ItemFactoryController,ItemFactoryDtos}.java`
- Test: `.../com/pms/item/ItemFactoryApiIT.java`

**Interfaces:**
- Consumes: `ScopeGuard`/`ScopeContext` (`can`, `factoryIds`), `LocationDirectory.exists("FACTORY", id)`, `ScopeCatalog.factoryOfWarehouse(UUID)`.
- Produces: `ItemFactoryRequest(boolean active, UUID defaultWarehouseId?, BigDecimal reorderPoint?, BigDecimal safetyStock?)`, `ItemFactoryResponse(UUID itemId, UUID factoryId, boolean active, UUID defaultWarehouseId, BigDecimal reorderPoint, BigDecimal safetyStock)`.
- Endpoints: `PUT /api/v1/factories/{factoryId}/items/{itemId}` (upsert; requires `ITEM_MANAGE` for that factory; audit `ITEM_FACTORY_SET`), `GET /api/v1/factories/{factoryId}/items` (items activated there with the master's code/name/kind/baseUom in `ItemFactoryListItem`; requires `ITEM_VIEW` for that factory), `GET /api/v1/items/{id}/factories` (activation rows for the item **restricted to factories in the caller's `ITEM_VIEW` scope**).
- Rules: factory not visible to the caller → 404 (also for non-existent); visible but lacking `ITEM_MANAGE` → 403; item not found → 404; inactive item cannot be newly activated (422; deactivating an existing activation is allowed); `defaultWarehouseId` must belong to `factoryId` (else 422); `reorderPoint`/`safetyStock` ≥ 0; deactivating an item at master level leaves existing activations untouched but they are returned with `itemStatus`.

- [ ] **Step 1: Write failing tests** (fixture: legal entity, factories A and B, warehouses WA in A and WB in B; users: org admin, `managerA` (`SUPER_ADMIN` scoped to A), `viewerA` (`VIEWER` scoped to A), a `VIEWER` at ORG): `managerA` activates item at A with `WA` → 200; same with `WB` → 422; `managerA` on factory B → 404; `viewerA` PUT → 403; `viewerA` GET `/factories/A/items` → 200 and GET `/factories/B/items` → 404; `GET /items/{id}/factories` for `viewerA` lists only A's row while the org-wide viewer sees A and B; inactive master cannot be newly activated (422) but an existing activation can be switched off; negative reorder point → 422; every successful PUT writes one `ITEM_FACTORY_SET` audit row with the factory id.
- [ ] **Step 2: Run** `./mvnw -q -Dtest=ItemFactoryApiIT test`. Expected: FAIL.
- [ ] **Step 3: Implement** with explicit scope checks in the service (same pattern as `OrgService`).
- [ ] **Step 4: Run** the test. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms): add per-factory item activation`.

### Task 5: Architecture rules, `/me` and docs for the backend

**Files:**
- Modify: `.../architecture/StandaloneArchitectureTest.java`, `PMS/pms-backend/README.md`, `docs/architecture/04-pms-database-design.md` (§4: note Phase 2a decisions: global master, permissions, immutable code/kind/baseUom, no multi-hop conversions), `docs/architecture/05-roadmap-and-base-code-plan.md` (Phase 2 slices table + 2a progress)

**Interfaces:**
- Produces ArchUnit rules: `com.pms.item..` must not depend on `com.pms.org..` or `com.pms.iam..`; item repositories (`com.pms.item..Repository` subtypes) may only be used from classes in `com.pms.item..` named `*Service`.

- [ ] **Step 1: Write the rules** (they should pass; mutation-check each by temporarily adding a violating class, then remove it).
- [ ] **Step 2: Run the full backend suite** `./mvnw -q test`. Expected: all PASS.
- [ ] **Step 3: Update docs** as listed.
- [ ] **Step 4: Commit** `test(pms): enforce item module boundaries; document item master`.

### Task 6: Web — API layer, navigation and item list

**Files (under `PMS/pms-web/src/`):**
- Create: `features/items/{types,api,hooks}.ts`, `features/items/ItemListPage.tsx`
- Modify: `lib/navigation.ts`, `App.tsx`
- Test: `features/items/ItemListPage.test.tsx`, `lib/navigation.test.ts`

**Interfaces:**
- Produces types mirroring the backend DTOs (`Item`, `ItemInput`, `ItemKind`, `Uom`, `Conversion`, `Category`, `ItemFactoryRow`) and `itemsApi` (`list(params)`, `get`, `create`, `update`, `deactivate`, `activate`, `factories(itemId)`, `setFactory(factoryId, itemId, input)`, `uoms`, `createUom`, `conversions`, `createConversion`, `categories`, `createCategory`, `updateCategory`).
- Navigation: group **Items & BOM** gets enabled entries `/items` ("Items", permission `ITEM_VIEW`) and `/items/setup` ("Units & categories", permission `ITEM_VIEW`); the Phase-1 hidden placeholder `/items` entry is replaced.
- `ItemListPage`: table (code, name, kind, base UoM, tracking chips *Lot* / *Serial*, status), search box (`q`), kind filter, "New item" button visible with **org-wide** `ITEM_MANAGE`, rows link to `/items/:id`.

- [ ] **Step 1: Write failing tests:** nav shows Items and Units & categories with `ITEM_VIEW` and hides them without; list shows rows with tracking chips and status; typing in search calls `api.list` with `q`; kind filter passes `kind`; "New item" hidden without org-wide `ITEM_MANAGE` (also when only held at one factory); empty state text.
- [ ] **Step 2: Run** `npm test` in `PMS/pms-web`. Expected: FAIL.
- [ ] **Step 3: Implement** (debounce search by 300 ms using a small hook; no new dependency).
- [ ] **Step 4: Run** `npm test && npm run lint && npm run build`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add item list and navigation`.

### Task 7: Web — item form

**Files:** Create `features/items/ItemFormDialog.tsx`; Test `features/items/ItemFormDialog.test.tsx`; Modify `ItemListPage.tsx` (open dialog).

**Interfaces:**
- `ItemFormDialog` props `{ open: boolean; onClose: () => void; item?: Item }` — create mode when `item` is absent. zod schema mirrors the backend rules: code (create only) pattern/length, name required, kind (create only), base UoM (create only, from `uoms`), optional category (from `categories`), tracking checkboxes, shelf life (positive integer; disabled and cleared unless *Lot tracked* is checked), GTIN (digits, 8/12/13/14 with check digit — port `Gtin.isValid` to `src/lib/gtin.ts` with its own unit tests), purchased/manufactured/sold flags, standard cost ≥ 0. Edit mode sends `version` and shows code/kind/base UoM read-only.

- [ ] **Step 1: Write failing tests:** required messages; code pattern error; lower-case code is shown upper-cased on submit; shelf-life field disabled until *Lot tracked* is ticked and a stored shelf life is cleared when lot tracking is unticked; invalid GTIN message; valid submit calls `api.create` with the exact payload; edit mode shows code/kind/UoM read-only and `api.update` receives `version`; a 409 response shows "changed by someone else — reload" instead of silently closing; `gtin.test.ts` mirrors the backend vectors.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test && npm run lint && npm run build`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add item create and edit form`.

### Task 8: Web — item detail and factory activation

**Files:** Create `features/items/ItemDetailPage.tsx`, `ItemFactoryDialog.tsx`; Test `features/items/ItemDetailPage.test.tsx`; Modify `App.tsx` (`/items/:id`, permission `ITEM_VIEW`).

**Interfaces:**
- `ItemDetailPage`: master data, Edit and Deactivate/Activate buttons (org-wide `ITEM_MANAGE`), table "Active in factories" from `itemsApi.factories(id)` (shows factory name via the factories list, default warehouse, reorder point, safety stock), button "Set in factory" opening `ItemFactoryDialog` (factory select limited to factories from `GET /api/v1/factories`, active switch, default warehouse select from that factory's warehouses, reorder point, safety stock) visible when the user holds `ITEM_MANAGE` at least for some factory (`hasPermission`); 404 → "Item not found" message.

- [ ] **Step 1: Write failing tests:** shows master and factory rows; 404 message; Edit/Deactivate hidden without org-wide manage; "Set in factory" calls `api.setFactory(factoryId, itemId, {active, defaultWarehouseId, reorderPoint, safetyStock})`; switching the factory in the dialog reloads the warehouse options; negative numbers blocked client-side.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test && npm run lint && npm run build`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add item detail and factory activation`.

### Task 9: Web — units and categories setup page

**Files:** Create `features/items/SetupPage.tsx`, `UomFormDialog.tsx`, `ConversionFormDialog.tsx`, `CategoryFormDialog.tsx`; Test `features/items/SetupPage.test.tsx`; Modify `App.tsx` (`/items/setup`).

**Interfaces:** Tabs *Units*, *Conversions*, *Categories*. Units table + "New unit" (org-wide manage); Conversions table (global and item-specific, item column) + "New conversion" (from, to, factor > 0, optional item) showing server error text for dimension mismatch; Categories as an indented tree built from the flat list + "New category" (parent select) and an Active switch.

- [ ] **Step 1: Write failing tests:** tabs render their data; create unit/conversion/category call the right API with validated payloads; factor ≤ 0 blocked; tree indents children; management buttons hidden without org-wide `ITEM_MANAGE`.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test && npm run lint && npm run build`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pms-web): add units, conversions and categories setup`.

### Task 10: Documentation and verification

- [ ] **Step 1: Update** `PMS/pms-web/README.md` (new pages), `PMS/README.md` (status), `docs/architecture/05-roadmap-and-base-code-plan.md` (Phase 2a marked complete with test counts).
- [ ] **Step 2: Run full verification:** backend `./mvnw -q test` (all `*Test` and `*IT`), web `npm test && npm run lint && npm run build`, `git diff --stat <base> -- SMS` empty, `grep -rE "com\.sms|sms-web" PMS --include=*.java --include=*.ts --include=*.tsx` only matches the ArchUnit test.
- [ ] **Step 3: Commit** `docs(pms): mark phase 2a complete`.

---

## Self-review notes

- **Spec coverage:** doc 04 §4 tables (`uom`, `uom_conversion`, `category`, `item`, `item_factory`) are all in V5; `item_supplier` is deliberately deferred to slice 2c (procurement). Tracking configuration (serial/lot flags + policies, shelf life) is in Tasks 3 and 7. Per-factory activation with default warehouse/reorder/safety stock is Task 4. Permission model follows `02-architecture.md` §9 (global master, scoped activation).
- **Type consistency:** DTO names (`ItemRequest`, `ItemUpdateRequest`, `ItemResponse`, `ItemFactoryRequest/Response`, `CategoryRequest/Response`, `UomRequest/Response`, `ConversionRequest/Response`) are used identically in Tasks 1–4 and mirrored by the web types in Task 6.
- **Open choices left to the implementer:** JSON column mapping technique (Task 3), debounce utility (Task 6).
- **Risks:** `SUPER_ADMIN` must be granted the new permissions explicitly (called out in Global Constraints); existing users with cached permissions get them on the next request because authorities are read per request.
