# PMS Phase 3b — Routing, versions, approval and workstation assignment (design)

Status: built on the same approved pattern as 3a (user said "start 3b"); the calls below are mine and open to correction. Source: `docs/architecture/04-pms-database-design.md` §5 (routing mirrors BOM).

## Intent
A product needs a defined sequence of operations (cut, assemble, pack…) with times, so work orders (3c) can snapshot an approved routing and plan labour/machine time. Factories then say which of their own workstations performs each operation.

## Goals
- One global routing per manufactured item; versions DRAFT → IN_REVIEW → APPROVED → SUPERSEDED/RETIRED, same rules as BOM (four-eyes, frozen after approval, copy to a new draft, one open + one approved version).
- Operations: sequence, name, **workstation type**, setup minutes, run minutes per unit, QC required flag.
- **Workstation assignment** per (operation, factory): which workstation of that factory does the operation. Assignments are factory data and stay editable after approval; the approved operations themselves are frozen.
- Web: routing list/detail/editor, approve/reject/retire, and an assignment panel on the approved version.

## Non-goals
Routing diff, parallel/branching operations, alternative workstations, work-order operations (3c), costing rates, linking BOM lines to operations (`routing_operation_ref`), workstation create/edit API/UI (only listing is added).

## Approaches
1. **Type on the operation, assignment table per factory (chosen).** Routing stays global and frozen; factories bind their own workstations without new versions.
2. Workstation id on the operation: forces factory-specific routings and a new version per factory change.
3. Type only, no assignment: leaves "workstation assignment" (roadmap) undone and pushes the choice to every work order.

## Design (my calls)
- Schema `rtg` (`V11__routing.sql`, stacked on 3a's `V10__bom.sql`; renumber on merge if needed): `routing(item_id unique, current_version_id)`, `routing_version` (as `bom_version`), `routing_operation(seq, name, workstation_type, setup_min, run_min_per_unit, qc_required, description)`, `operation_assignment(routing_operation_id, factory_id, workstation_id)`.
- Permissions: `ROUTING_VIEW` (any scope), `ROUTING_MANAGE` and `ROUTING_APPROVE` (organization-wide), `ROUTING_ASSIGN` (factory scope). SUPER_ADMIN all; FACTORY_MANAGER view + assign; VIEWER view.
- An assignment needs: APPROVED version, workstation active, in that factory, with `type` equal (case-insensitive) to the operation's workstation type. Factory not visible → 404; visible without `ROUTING_ASSIGN` → 403.
- Workstations are owned by `org`; routing reads them through a new `platform.scope.WorkstationDirectory` implemented by org. A read-only `GET /api/v1/routings/workstations?factoryId=` feeds the pickers.
- Approval re-validates (≥1 operation, unique positive seq, type present, times ≥ 0) and locks the routing row so concurrent approvals have one winner.
