# PMS Phase 3c-2 — Work order execution: issue, return, consume, scrap, output, complete (design)

Status: same working pattern as 3a–3c-1 (user said "Start 3c-2"); the calls are mine and open to correction. Source: `docs/architecture/04-pms-database-design.md` §8.

## Dependencies
Needs 3c-1 (released work orders with material requirements) and the 2b inventory posting service. Does not need 2c-2 or 2d.

## Intent
Move real materials through a released work order and end with finished goods in stock, with a complete record of which component lots went into which output lot.

## Goals
- **Issue** component stock to the order (posts `ISSUE_TO_WO`, class RAW, OUT), choosing warehouse, bin and lot (and serials) explicitly.
- **Return** unused issued stock (posts `RETURN_FROM_WO`, class RAW, IN).
- **Consume** and **scrap** record what was actually used or lost from the issued quantity, per component lot (work-order records only).
- **Output** finished goods (posts `OUTPUT`, class FG, IN) into a new lot (lot number from the user, serials when the item needs them).
- **Complete** the order when output exists and no WIP is left over.
- **Genealogy**: per order (consumed lots → output lots) and a lot trace (forward from a component lot, backward from an output lot).
- All stock-changing calls require an `Idempotency-Key`; a repeat returns the original result with `duplicate = true`; a reused key for a different request is 409. Every action is audited and appends rows to an append-only `wo_movement` table.
- Web: execution panel on the work-order page (issue/return/consume/scrap/output/complete dialogs), movements list, genealogy view.

## Non-goals
Reservations / soft holds (need an inventory API and FEFO policy, planned 3c-3), BACKFLUSH automation (BACKFLUSH lines behave as manual and are flagged), WIP-class stock rows and WIP valuation, output quality status/QC, operation start/complete, mobile, close, costing.

## Approaches
1. **Virtual WIP, ledger only at the edges (chosen).** Stock leaves RAW at issue and enters FG at output; WIP quantity = issued − returned − consumed − scrapped, derived from `wo_movement`. No change to the inventory module or its ledger vocabulary.
2. WIP-class balances: needs new IN/OUT movement kinds (migration to the ledger check constraint) and a WIP location model; worth doing when costing/WIP reporting needs it.
3. Post consumption to the ledger: double-counts stock that already left at issue.

## Design (my calls)
- `V12__work_order_execution.sql`: `wo.wo_movement` (kinds ISSUE, RETURN, CONSUME, SCRAP, OUTPUT; append-only trigger), `wo.wo_command` (idempotency), new columns `completed_base_qty`, `actual_start`, `actual_end` on the order and `scrapped_qty` on requirements. Permission `WO_EXECUTE` (factory scope; SUPER_ADMIN and FACTORY_MANAGER).
- Rules: order must be RELEASED or IN_PROGRESS (the first issue starts it); ON_HOLD, DRAFT and closed orders refuse execution. Net issued (issued − returned) may not exceed the requirement; consume/scrap/return are limited by the WIP of that component **lot**; output may not exceed 110 % of planned (my constant). Lot-tracked components need a lot id; serial-tracked need serials (inventory validates).
- Posting goes only through `InventoryPostingService`; `wo` never touches `inv.*`. `PostingResult` gains `lotId` so output lots can be recorded. Source document for ledger rows is the batch (`WO_ISSUE` / `WO_RETURN` / `WO_OUTPUT`, batch id = the Idempotency-Key, line = index), which also makes postings idempotent.
- Per work order, every action takes a row lock on the order, so concurrent executions cannot oversubscribe a requirement.
- Complete needs output > 0 and zero WIP; sets COMPLETED and `actual_end`. Cancel stays refused once anything was issued.
