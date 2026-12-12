# PMS Phase 3c-1 — Work orders: create, release with snapshot, hold, cancel (design)

Status: same working pattern as 3a/3b (user said "continue to 3c if no dependency"); the calls are mine and open to correction. Source: `docs/architecture/04-pms-database-design.md` §8.

## Dependencies
Needs only finished work: item master (2a), inventory/posting (2b), approved BOM versions (3a) and routing versions + workstation assignment (3b). It does not need 2c-2 (pallets/putaway) or 2d (mobile). No stock moves in this slice.

## Intent
A planner creates a work order for a manufactured item in one factory, then releases it. Release freezes exactly what to build and with what: the approved BOM version and routing version at that moment, the scaled material requirements, and the operations with the factory's assigned workstations.

## Goals
- Work order per factory: item, planned quantity + unit, optional planned dates, priority, optional output warehouse. Document number `WO/{FACTORY}/{MM}/{YYYY}/{NNNN}`.
- Lifecycle now: DRAFT → RELEASED ⇄ ON_HOLD, and DRAFT/RELEASED/ON_HOLD → CANCELLED (reason required). Later slices add IN_PROGRESS, COMPLETED, CLOSED (already allowed by the schema).
- **Release** (needs `WO_RELEASE`): requires an APPROVED BOM; the routing is optional. It stores `bom_version_id` / `routing_version_id`, writes one material requirement per BOM line and one operation per routing operation, so later BOM/routing changes never alter the order.
- Requirement quantity (component base unit) = line qty × (planned qty in BOM base unit ÷ BOM base qty) ÷ (yield % ÷ 100) ÷ (1 − scrap % ÷ 100), 4 decimals. Operation planned minutes = setup + run per unit × planned qty (in item base unit).
- Status history table; every change audited.
- Web: list with filters, create dialog, detail page (header, requirements, operations, history, actions).

## Non-goals (3c-2 and later)
Reservations, material issue/return, consumption, output, scrap, completion, genealogy, production plan/plan lines, parent/child orders, mobile.

## Approaches
1. **Snapshot at release, bind nothing at DRAFT (chosen).** Planners can edit freely; the frozen copy is created in one transaction.
2. Snapshot at creation: forces a new order whenever a BOM is revised before release.
3. Reference BOM version without copying lines: breaks the doc's rule that later changes never alter running orders.

## Design (my calls)
- Schema `wo` (`V11__work_orders.sql`): `work_order`, `wo_operation`, `wo_material_requirement`, `wo_status_history`. All ids to other modules are plain ids (no FKs into `bom`/`rtg`/`org`), validated through public interfaces.
- `bom` exposes `BomQuery`, `routing` exposes `RoutingQuery`; `wo` depends on those and on `ItemQuery`/`UomService`/platform scope only (ArchUnit + source-grep tests).
- Permissions (all factory-scoped): `WO_VIEW`, `WO_MANAGE` (create/edit draft/hold/resume/cancel), `WO_RELEASE`. SUPER_ADMIN all; FACTORY_MANAGER all three; VIEWER view. Out-of-scope factory → 404; in scope without permission → 403.
- Item must be FINISHED_GOOD/SEMI_FINISHED and activated in the factory. Draft edits use optimistic locking (`version`).
- Operations without a workstation assignment in that factory are allowed (workstation null) and flagged in the UI.
