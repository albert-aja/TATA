# PMS Phase 3a — BOM, versions, approval (plan)

Design: `docs/superpowers/specs/2026-12-12-pms-phase3a-bom-design.md`. Branch `feat/pms-phase3a-bom` (worktree `../SMS-3a`, off `main`). Migration is `V10__bom.sql` (after 2c-1's `V8`); 2c-2 also plans `V9`, so the second branch to merge renumbers.

### Task 1: Schema, permissions, item `kind` in `ItemInfo`
- [ ] `BomSchemaIT`: tables exist; trigger blocks editing lines/header of APPROVED versions; one open and one APPROVED version per BOM; permissions seeded with the role sets in the design.
- [ ] `V10__bom.sql`; add `kind` to `ItemInfo` and `ItemQueryService`.
- [ ] Commit `feat(pms): add bom schema`.

### Task 2: BOM API (create, get, list, edit draft, new version, discard)
- [ ] `BomApiIT`: create (201), duplicate item 409, non-manufactured item/inactive item/self-component/duplicate component/bad unit/qty ≤ 0 → 422; no permission 403; factory-scoped manager cannot manage 403; creator-only edit; stale version 409; new version copies lines; second open version 409; discard.
- [ ] Implement `com.pms.bom` (`BomService`, controller, DTOs).
- [ ] Commit `feat(pms): add boms and draft versions`.

### Task 3: Approval, retire, cycle check, diff
- [ ] Tests: submit→approve; submitter cannot approve (403); reject needs note and returns to DRAFT; approve supersedes the previous version and moves `current_version_id`; approved version immutable via API (409) and SQL (trigger); cycle A→B→A blocked at approval; component deactivated after save blocks approval; concurrent double approve → one wins; retire; diff added/removed/changed.
- [ ] Implement; commit `feat(pms): bom approval, retire and diff`.

### Task 4: Architecture rules
- [ ] `BomOwnershipTest` (only `com.pms.bom` mentions `bom.` tables); ArchUnit: bom does not touch item/inventory internals, inventory/item do not depend on bom. Full backend suite green. Commit `test(pms): bom isolation and architecture`.

### Task 5: Web
- [ ] `features/bom` (api, types, hooks), `BomListPage`, `BomDetailPage` (versions, actions gated like backend), draft editor dialog/page, diff view; routes `/bom`, `/bom/:id`; navigation entry "Bills of material" (`BOM_VIEW`). Tests per page; `npm test && npm run lint && npm run build`. Commit `feat(pms-web): add boms`.

### Task 6: Docs and verification
- [ ] Update architecture 04 §5 "Phase 3a decisions", roadmap 05, READMEs; run all checks; commit.
