# PMS Phase 3a — BOM, versions and approval (design)

Status: approved by the user's "execute" with the "global only" pick (2026-12-12). Source: `docs/architecture/04-pms-database-design.md` §5.

## Intent
A manufacturer must define what goes into a product, change that definition under control, and have work orders (phase 3b+) snapshot an approved version. 3a delivers BOM master, versions, lines, four-eyes approval and a version diff. No routing, work orders or mobile.

## Goals
- One BOM per manufactured item (FINISHED_GOOD or SEMI_FINISHED), many versions.
- Version lifecycle: DRAFT → IN_REVIEW → APPROVED → (SUPERSEDED | RETIRED). Reject sends IN_REVIEW back to DRAFT with a note.
- APPROVED/SUPERSEDED/RETIRED versions are immutable (DB trigger + service). A change is a new DRAFT copied from the latest version.
- Approver must differ from the submitter. Approving supersedes the previous APPROVED version.
- Approval checks: components active, units convert to the component base unit, no cycle through approved BOMs.
- Version diff (added / removed / changed lines).
- Web: BOM list, BOM detail with version history, draft editor, diff.

## Non-goals
Factory-specific versions and effectivity dates (add later; BOM is global like items). Substitutes, by-products, routing links, MRP, costing roll-up, work orders.

## Anti-goals
Editing an approved version in place. Approving your own submission.

## Approaches
1. **Global BOM, single open draft (chosen).** Smallest; `factory_id`/effectivity can be added as nullable columns later.
2. Factory-specific + effectivity now: matches the doc fully, adds scope and overlap rules before work orders need them.
3. Reuse a generic approval engine: none exists in PMS; adjustments use an inline four-eyes pattern, which BOM copies.

## Design (my calls)
- Schema `bom` (migration `V8__bom.sql` on this branch. The 2c-1 branch also has a `V8`, so whichever merges second renumbers its file (a contiguity test enforces this)): `bom(item_id unique, status, current_version_id)`, `bom_version(version_no, status, base_qty, base_uom, yield_pct, change_note, submitted_by, approved_by, decided_at, decision_note)`, `bom_line(line_no, component_item_id, qty_per_base, uom, scrap_pct, issue_method MANUAL|BACKFLUSH, is_optional, note)`.
- Partial unique indexes: one open (DRAFT/IN_REVIEW) and one APPROVED version per BOM.
- Permissions: `BOM_VIEW` (any scope), `BOM_MANAGE` and `BOM_APPROVE` (organization-wide only, like `ITEM_MANAGE`). SUPER_ADMIN has all; FACTORY_MANAGER and VIEWER have `BOM_VIEW`.
- Only the author edits, submits or discards a draft. Optimistic locking through `version`.
- Module `com.pms.bom` talks to items through `ItemQuery` (extended with `kind`) and `UomService`; it never touches item tables. Audit via `AuditService`.
- API under `/api/v1/boms` (list, create, get, new version, update draft, submit, approve, reject, discard, retire, diff).

## Left to the builder
Exact DTO names, error wording, page layout details.
