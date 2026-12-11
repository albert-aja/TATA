# Feature Recommendations — SMS, PMS and Shared Platform

> Date: 2026-12-11 · Author: Claude (recommendations, not commitments)
> Basis: `SMS/about_project.md` (feature groups, section 9 backlog), the current web navigation (`SMS/sms-web/src/components/AppLayout.tsx`), the worker app feature folders, and `docs/architecture/`.
> Purpose: ideas worth adding, from small UI polish to new modules and menus. Items already in the `about_project.md` backlog are **not repeated**; where I recommend raising their priority or changing their shape, I cite the backlog ID.

**Legend** — Priority: **P1** high value / do soon · **P2** worthwhile · **P3** nice to have. Effort: **S** days · **M** 1–3 weeks · **L** a month or more. Tag: `NEW` not in the backlog · `EXTENDS X.n` builds on an existing backlog item · `RAISE X.n` already listed, recommend higher priority.

Nothing here has been verified with users or stakeholders; priorities are my judgment from the documents. Treat business-policy items as questions for the owner, not as decisions.

---

## 1. Top 10 recommendations

| # | Recommendation | Why | Prio / Effort | Tag |
|---|---|---|---|---|
| 1 | **Real home dashboard** instead of landing on the Stores list | Today the root route `/` is "Stores". A manager's first screen should show what needs attention (see §3.1) | P1 · M | `NEW` |
| 2 | **Unified "My Work" inbox** (approvals + tasks + alerts + notifications in one place) | Approvals, Operational Tasks and notifications are separate menus; people must check three places | P1 · M | `EXTENDS O.2, O.3, L.3` |
| 3 | **Transactional outbox + durable idempotency** in SMS | Prerequisite for reliable integration with PMS, payments and e-commerce; documented but not implemented | P1 · M | `RAISE N.1, N.2` |
| 4 | **Backend data-scope enforcement** across SMS queries | Only a few files check store scope today; blocks safe multi-store growth | P1 · L | `RAISE N.5` |
| 5 | **CI pipeline** (build, tests, lint for all apps on every PR) | No automated gate exists; the repo now has two systems | P1 · S–M | `RAISE F.3` |
| 6 | **Sales return & refund workflow** with credit notes | Closes a major operational gap (returns today are only part of repossession/warranty) | P1 · L | `RAISE K.1, K.2` |
| 7 | **Integration console** (partner health, pending/dead events, replay) | Makes SMS⇄PMS and payment/webhook problems visible to non-developers | P2 · M | `NEW` (needs N.1) |
| 8 | **Demand-driven reorder suggestions** (min/max + sales velocity → suggested POs) | Turns existing stock, sales and procurement data into daily buying decisions | P2 · M | `EXTENDS P.3, K.3` |
| 9 | **Saved views + shareable filter URLs** on every grid | Cheap, daily-use productivity win | P2 · S–M | `RAISE E.11` |
| 10 | **Product/serial/lot "trace view"** (one screen: where did this unit/lot come from and go) | Becomes essential once PMS lots and serials flow into SMS; also helps warranty and recall | P2 · M | `NEW` |

---

## 2. SMS (Store Management) — new menus and modules

Current main menu (from `AppLayout.tsx`): Stores · Customers · Products · Price List · Inventory · Sales Orders · Suppliers · Purchase Orders · Trucks · Deliveries · Fleet & Tracking · Finance · Expenses & Budget · Returns & Warranty · HR & Payroll · Operational Tasks · Commission Tiers · Reports · Employees · Roles · Approvals. Grouped as Workspace / Commerce / Operations / Finance & people / Administration.

### 2.1 Recommended new menus

| Menu (group) | Contents | Prio / Effort | Tag |
|---|---|---|---|
| **Home / Dashboard** (Workspace) | Role-based landing: today's sales, pending approvals, overdue installments, deliveries today, low stock, alerts, my tasks | P1 · M | `NEW` |
| **My Work** (Workspace) | One inbox for approvals, assigned tasks, expiring documents, mentions, system alerts, with filters and bulk actions | P1 · M | `EXTENDS O.2, O.3` |
| **Returns** as its own menu (Commerce) | Sales returns, inspections, dispositions (restock / quarantine / repair / scrap), refunds, credit notes; today it is bundled with Warranty | P1 · L | `RAISE K.1, K.2` |
| **Purchasing workbench** (Operations) | Demand consolidation, purchase requisitions, reorder suggestions, supplier scorecards, receiving queue | P2 · L | `EXTENDS P.3, K.3, K.4` |
| **Warehouse** (Operations) | Receiving queue, putaway suggestions, stocktake sessions, label printing, display-unit tracking, aging buckets | P2 · M | `EXTENDS I.5, I.6, I.10` |
| **Integrations** (Administration) | Partner list, enable/disable, event log, retries, product/location links, health | P2 · M | `NEW` |
| **Audit & Security** (Administration) | Security audit log viewer (exists as an API), field-level change history, active sessions, device revocation | P2 · M | `EXTENDS O.7, N.7` |
| **Cash & Shifts** (Finance) | Cashier shift open/close, drawer balancing, petty cash float, handover notes | P2 · M | `RAISE D.7, L.2` |
| **Store Operations** (Operations) | Opening/closing checklists, recurring tasks with photo proof, issue log | P3 · M | `EXTENDS L.1, L.7, L.8` |
| **Document Center** (Administration) | Expiring contracts/warranties/agreements, templates, archive, retention | P3 · M | `EXTENDS O.1` |

### 2.2 Feature recommendations by domain

**Sales & customers**
- **Quote → order conversion with expiry** and a "quote follow-up" list for salespeople. P2 · M · `NEW`
- **Customer credit health badge** (on-time rate, current exposure vs limit) visible on the sales order screen at the moment of decision. P1 · S · `EXTENDS Customer 360`
- **Duplicate customer detection** (phone / NIK hash / name+address fuzzy match) with merge workflow and audit. P2 · M · `NEW`
- **Sales target vs actual per salesperson** card on the home dashboard and in the worker app. P2 · S · `EXTENDS M.11`
- **Warranty lookup by serial** on a single search box (customer, order, warranty status, claim history). P2 · S · `NEW`

**Pricing & catalog**
- **Margin guard on price approvals** (show margin before/after, block below threshold without approval). P1 · S · `RAISE P.32`
- **Bulk price/catalog import** from Excel with a validation preview and row-level error report. P2 · M · `NEW`
- **Product data completeness score** (images, specs, dimensions, weight, CBM missing) – needed by e-commerce and the truck-capacity matcher. P2 · S · `NEW`
- **Dimension/weight master fields** on variants as a prerequisite for `I.11` truck loading. P2 · S · `EXTENDS I.11`

**Inventory & warehouse**
- **Stock health panel** per store: available, reserved, in transit, aged > 90/180 days, negative-risk items. P1 · S · `EXTENDS I.10`
- **Inter-store transfer request** workflow (request → approve → dispatch → receive) using the same shipment concepts as PMS so one pattern serves both. P2 · M · `NEW`
- **Serial/lot trace view** (see Top 10 #10). P2 · M · `NEW`
- **Cycle-count scheduling** (ABC-based frequency) on top of existing stocktake sessions. P3 · M · `EXTENDS I.5`

**Procurement**
- **Supplier price history and "best supplier" hint** on PO creation. P2 · S · `EXTENDS K.4`
- **Receiving discrepancy photo evidence** and claim tracking. P2 · M · `EXTENDS K.5`
- **Auto-reorder suggestions** (see Top 10 #8). P2 · M

**Delivery & fleet** (already strong)
- **Delivery slot capacity planner** (customers pick slots only while capacity remains). P2 · M · `EXTENDS P.33`
- **Proof-of-delivery gallery** searchable by order/customer for disputes. P3 · S · `NEW`
- **Driver performance scorecard** (on-time rate, dwell time, failed deliveries, fuel per km). P3 · M · `EXTENDS Q.29, L.9`

**Finance, receivables & money management**
- **Promise-to-pay board** (kanban by due date, collector, amount) for collections managers. P2 · M · `EXTENDS J.3`
- **Collector route planning** for daily visits using GPS destinations. P2 · M · `EXTENDS M.7`
- **Month-end checklist** (cutoff status, unreconciled drawers, unposted items) before payroll/commission freeze. P2 · S · `NEW`
- **Accounting export** (CSV/Excel mapped to the external accounting tool) as a pragmatic alternative to building a full GL now. P2 · M · `EXTENDS H.* / ADR-01`

**HR & payroll**
- **Self-service payslip and attendance view** in the worker app. P2 · S · `NEW`
- **Leave calendar** with conflict warnings by store. P3 · S · `NEW`

**Reporting**
- **Report builder lite**: pick a dataset, columns, filters and save as a shared report. P3 · L · `NEW`
- **Scheduled report delivery management page** (list, pause, change recipients) for the existing digests. P2 · S · `EXTENDS G.9`
- **Store benchmarking heatmap** on the home dashboard for HQ. P2 · M · `RAISE G.5`

### 2.3 Web UI/UX improvements (SMS)

| Improvement | Notes | Prio / Effort | Tag |
|---|---|---|---|
| Landing page = dashboard, not Stores | see Top 10 #1 | P1 · M | `NEW` |
| Saved views, column presets, shareable URL state | consistent across Sales Orders, Inventory, Finance | P1 · S–M | `RAISE E.11` |
| Row virtualization for large tables | needed for aging and stock lists | P2 · M | `RAISE E.10` |
| Recently viewed + favorites + shortcut cheatsheet (`?`) in the command palette | already listed as proposed enhancements of Feature 15.1 | P2 · S | `EXTENDS 15.1` |
| `prefers-color-scheme` auto theme | listed under Feature 15.2 | P3 · S | `EXTENDS 15.2` |
| Consistent empty states, skeletons and inline validation patterns | one shared component set; reduces per-page variation | P2 · S | `NEW` |
| Breadcrumbs with entity status chip and a persistent "primary action" area | faster orientation on long documents (SO, PO) | P2 · S | `NEW` |
| Document timeline panel (who did what, when) on every document | reuse audit data; pairs with field-level history | P2 · M | `EXTENDS O.7` |
| Undo window after bulk actions | listed | P3 · M | `RAISE O.13` |
| Async export jobs with progress | listed | P2 · M | `RAISE O.11` |
| Accessibility pass (keyboard flow, contrast, focus, screen-reader labels) | do before adding more screens | P2 · M | `NEW` |
| Role-aware menu: hide what a role can never use (UI only — backend still enforces) | less clutter for store staff | P2 · S | `NEW` |
| Bahasa Indonesia / English consistency audit | i18n exists; check missing keys with a CI script | P3 · S | `NEW` |

### 2.4 Worker mobile app (SMS)

- **Unified task home**: today's deliveries, surveys, collections, tasks, with offline status per item. P1 · M · `EXTENDS N.3`
- **Scanner feedback patterns** (success/duplicate/error) – already listed; do it with the PMS mobile app so both share the behaviour. P2 · S · `RAISE C.7`
- **Sync status center**: queued items, retry, conflicts with plain-language resolution. P1 · M · `EXTENDS N.3`
- **Pair scanner** for split electronics / multi-box furniture. P2 · M · `RAISE M.12`
- **Salesperson quick quote** with financing simulator and QR hand-off to the cashier. P2 · M · `EXTENDS G.22, M.11`
- **Payslip / attendance self-service**. P2 · S · `NEW`

### 2.5 E-commerce (web and mobile)

- **Order status timeline with delivery ETA and reschedule link** consistently on web and app. P2 · S · `EXTENDS P.33`
- **Back-in-stock and price-drop alerts** unified under one notification center. P2 · S · `EXTENDS P.34`
- **Showroom availability indicator** (already listed). P2 · M · `RAISE P.34 (showroom)`
- **Installment simulator** on product pages using the same rules as the calculator (single source of truth from backend). P2 · M · `NEW`
- **Order-issue self-service** (damaged item, missing part) creating a return/claim case. P2 · M · `EXTENDS K.1`

### 2.6 Platform, security and reliability (SMS)

- Outbox, idempotency, offline sync states, data-scope hierarchy, MFA and session revocation, observability: **RAISE N.1–N.7** — they unblock everything else.
- **Feature flags** (simple table + admin page) so integration and risky modules can ship dark. P2 · S · `NEW`
- **Rate limiting and brute-force protection** on staff login endpoints (storefront already has a gateway filter). P2 · S · `NEW`
- **Backup restore drill** documented and rehearsed, not only the backup script. P1 · S · `EXTENDS A.8`
- **CORS and permit-all review** (wildcard origins with credentials; print route is public). P1 · S · `NEW` (found in `docs/architecture/01-assessment.md`)
- **Correct `about_project.md`** to match reality (e.g. outbox is described as present but is not in the code). P1 · S · `NEW`

---

## 3. PMS (Production Management) — recommended capabilities

The roadmap in `docs/architecture/05-roadmap-and-base-code-plan.md` covers the core. These are additions that improve adoption and daily use.

### 3.1 Production Web — suggested menu structure

| Menu | Pages |
|---|---|
| **Home** | Factory dashboard: WOs today, delayed WOs, material shortages, QC holds, stock alerts, shift output vs plan |
| **Planning** | Production plan, demand list, schedule board (Gantt-lite), capacity view (later) |
| **Work Orders** | List/board, detail with operations, materials, outputs, scrap, genealogy, cost |
| **Items & BOM** | Items, categories, UoM, BOMs with version compare, routings |
| **Warehouse** | Receiving, putaway, stock by bin/lot/pallet, transfers, adjustments, counts, labels |
| **Quality** | Inspection plans, inspections queue, defects, NCR, rework |
| **Shipping** | Staging, pallets, loading verification, shipments, (later) store transfers |
| **Costing** | Cost rates, WO cost, variances |
| **Reports** | Inventory, WIP, yield/scrap, QC trends, on-time performance |
| **Admin** | Factories, warehouses, bins, workstations, staff, roles, scopes, audit log, (later) integrations |

### 3.2 Feature recommendations

| Feature | Why | Prio / Effort |
|---|---|---|
| **Material shortage view** per WO and per plan (what is missing, when it arrives) | The most common daily planning question | P1 · M |
| **BOM version compare** (diff of lines, quantities, substitutes) | Safe change control | P1 · S |
| **Where-used and genealogy trace** (raw lot → WO → FG lot → pallet → shipment) | Recalls, quality investigations, links to SMS trace view | P1 · M |
| **Pallet label designer + reprint log** | Labels are central to warehouse flow; avoid ad-hoc templates | P1 · M |
| **Dashboard of holds** (quarantine lots, open NCRs, blocked WOs) | Keeps quality issues visible | P2 · S |
| **Shift handover notes** per workstation/line | Continuity between shifts | P2 · S |
| **Downtime reasons capture** (simple codes) feeding OEE-lite | Cheap first step to OEE | P2 · M |
| **Rework loop tracking** (rework WO linked to the original) | Cost and quality accuracy | P2 · M |
| **Cycle-count scheduling** by ABC class | Less disruptive than full counts | P2 · M |
| **Expiry / FEFO alerts** for lot-tracked materials | Prevents waste | P2 · S |
| **Supplier incoming-quality scorecard** (rejection rate by supplier/material) | Feeds procurement decisions | P2 · M |
| **Simple production calendar** (holidays, shifts) used by scheduling | Needed before scheduling is credible | P2 · S |
| **Operator skill/workstation authorization** (who may run which operation) | Safety and quality | P3 · M |
| **Maintenance requests** from the shop floor (before full maintenance module) | Captures machine issues early | P3 · M |
| **Subcontracting orders** (send material out, receive semi-finished back) | Common in manufacturing; reuse procurement + WO | P3 · L |

### 3.3 Production Mobile — recommendations

- **Role-based home** (warehouse operator vs production operator vs QC inspector) showing only their actions. P1 · S
- **Guided scan flows** with step prompts (scan pallet → scan bin → confirm) and error-proofing (wrong item/lot warns before posting). P1 · M
- **Offline status chip on every screen** and a sync queue page; reuse the SMS worker design. P1 · M
- **Large-touch, glove-friendly UI** and high-contrast mode for factory lighting. P2 · S
- **Voice/haptic/audible scan feedback** shared with the SMS worker app. P2 · S
- **Photo capture with annotation** for QC defects. P2 · M
- **Quick-count mode** (scan, enter quantity, next) for stock counts. P2 · S
- **Device/session binding** (which handheld, which user) for audit. P2 · S

---

## 4. Cross-platform recommendations (SMS + PMS + shared)

| Recommendation | Detail | Prio / Effort |
|---|---|---|
| **Shared design system** | A small package of tokens, components and patterns (web: React/MUI; mobile: Flutter theme) so SMS, PMS and e-commerce feel like one product. Extract after PMS web has a few screens, not before. | P2 · M |
| **Unified notification model** | Same notification types, preferences and quiet hours in SMS and PMS; each system keeps its own delivery. | P2 · M |
| **One "Trace" concept** | Serial / lot / pallet / shipment trace views share vocabulary and URL shapes in both systems. | P2 · M |
| **Integration console** | See §2.1 — partner health, dead letters, replay; the same component in both systems. | P2 · M |
| **Identity admin helper** | Admin page showing "this Supabase user has profiles in: SMS ✓ PMS ✗" without crossing databases (via an optional lookup contract), reducing duplicate admin work. Only if ADR-003 pain appears. | P3 · M |
| **Common audit log viewer** | Same UX in both systems for who/what/when/before/after. | P2 · S–M |
| **API contract tests in CI** | OpenAPI/JSON Schema validation for `contracts/` in both pipelines. | P1 · S |
| **Environment banners and demo data** | "TEST ENVIRONMENT" banner and seeded demo tenants (for example the RAMU store) to avoid mistakes and ease demos. | P3 · S |

---

## 5. Quick wins (each under a week)

1. Home dashboard v1 with five cards (sales today, approvals waiting, deliveries today, low stock, overdue installments).
2. Keyboard shortcut cheatsheet and recently viewed list in the command palette.
3. `prefers-color-scheme` default theme.
4. Show customer credit health badge on sales order screen.
5. Margin-before/after on price approval dialogs.
6. Stock health panel per store.
7. Warranty lookup by serial.
8. Scheduled report management page.
9. Environment banner and build/version footer in all web apps.
10. CI workflow for the PMS backend and SMS backend tests.
11. CORS tightening and public-route review in SMS.
12. Fix outdated statements in `about_project.md`.

## 6. Deliberately not recommended now

- A full in-house general ledger before deciding build-vs-integrate (ADR-01); prefer an accounting export.
- A shared product master service, or any shared database between SMS and PMS.
- AR/3D room staging, LiDAR scanning and BLE beacon items (`P.40`, `P.41`, `R.*`) until core operations, CI and integration reliability are in place.
- Microservices or a message broker before outbox/inbox volumes justify them.
- Building MRP/advanced scheduling in PMS before the warehouse, BOM and work-order basics are stable in a pilot factory.

## 7. Suggested sequencing (one possible order)

1. **Foundations:** CI, outbox + idempotency, data-scope enforcement, CORS review, docs correction.
2. **Daily-use wins:** home dashboard, My Work inbox, saved views, margin guard, stock health, credit health badge.
3. **PMS core** per the roadmap (platform → warehouse → BOM/work orders → quality/costing → dispatch).
4. **Operational depth in SMS:** returns & refunds, purchasing workbench, cash & shifts, warehouse menu.
5. **Integration (optional):** trace view, integration console, shipment flow.
6. **Advanced:** forecasting, route optimization, report builder, IoT.
