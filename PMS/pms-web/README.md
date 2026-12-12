# pms-web

Production Web for the standalone PMS (React 19, TypeScript, Vite, MUI). It talks only to `pms-backend`; it has no dependency on the SMS apps.

## Status — Phase 2c-2

Pallets (Phase 2c-2): **Pallets** (SSCC-18 list, create, contents editor with lot/serial rules, close/reopen, label print with barcode text, consistency warning) and **Putaway** (tasks created from a pallet, completed with an `Idempotency-Key` that is reused on retry). Phase 2c-1:

Procurement (Phase 2c-1): **Suppliers** (organization-wide manage), **Purchase orders** (list, form, detail with submit / approve / reject / cancel / close; approver is never the submitter) and **Goods receipts** (form prefilled from a PO, lot/serial/bin/expiry inputs, detail with post / cancel). Posting a receipt sends an `Idempotency-Key` header; a retry of the same attempt reuses the key. 
## Phase 2b

Inventory (Phase 2b): **Warehouse → Stock** (filters, lot/expiry, reconcile ledger vs balances), **Ledger** (signed movements, serials, reversals, limit and date range) and **Adjustments** (list, create/edit form with lot and serial rules, detail with submit / approve / reject / cancel; the approver can never be the submitter). Bins are managed from the warehouse rows on the factory page. Phase 2a:

Item master (Phase 2a): **Items** (list with search/kind filter, create/edit with lot/serial tracking, GTIN and shelf-life rules, detail page with per-factory activation) and **Units & categories** (units, global conversions, category tree). Masters are global; "Set in factory" is per factory. Bills of material (Phase 3a): **Bills of material** list, a BOM page with version history, draft editor, submit/approve/reject/retire (gated like the backend) and a version-compare view. Routings (Phase 3b): **Routings** list, a routing page with version history, draft editor, submit/approve/reject/retire, and a per-factory workstation assignment panel on the approved version. Work orders (Phase 3c-1): **Work orders** list with filters, create/edit dialog, and a detail page with requirements, operations (missing workstations flagged), history, and release/hold/resume/cancel. Execution (3c-2): issue/return/consume/scrap/output dialogs (each with a retry-safe Idempotency-Key), Complete, a movements list and a genealogy panel. Phase 1 features:

Login (Supabase email/password), session loaded from `GET /api/v1/me`, permission-filtered navigation, Home, and Admin pages: factories/warehouses/legal entities, staff with scope grants, roles. Menu groups for later phases (Planning, Work Orders, Items & BOM, Warehouse, Quality, Shipping, Costing, Reports) are defined in `src/lib/navigation.ts` and stay hidden until built.

Menu visibility only hides UI. Every request is authorised by the backend; a 401 signs the user out.

## Run

```powershell
cd PMS/pms-web
copy .env.example .env      # then fill VITE_SUPABASE_URL and VITE_SUPABASE_ANON_KEY
npm install
npm run dev                 # http://localhost:5174 (backend expected at http://localhost:8081)
```

Other scripts: `npm test`, `npm run lint`, `npm run build`.

## First login

1. Create the user in Supabase Auth (email + password) and copy its user id.
2. Start `pms-backend` with `PMS_BOOTSTRAP_ADMIN_ISSUER` (the Supabase `.../auth/v1` URL) and `PMS_BOOTSTRAP_ADMIN_SUBJECT` (the user id). The first start creates a super admin with organization-wide access.
3. Sign in, create a legal entity and a factory, then create staff profiles and grant roles per factory/warehouse.

The Supabase JWT must carry `app_metadata.principal_type = "staff"`; set it on the user (Supabase dashboard or admin API). Users without it, or without a PMS staff profile, are rejected by the backend.
