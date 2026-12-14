# Runbook 03 — Pilot Cutover & Hypercare Checklist

Reference: `docs/architecture/12-go-live-and-pilot.md` §4.

## 1. Timeline
| Window | Activities |
|---|---|
| **T-14 d** | Freeze master data templates (items, UoMs, BOMs, routings, warehouses, bins, workstations, shifts); run rehearsal import & validation. |
| **T-7 d** | Complete staff profile bindings, role/scope grants, printer/scanner hardware validation, and role-based operator training. |
| **T-2 d** | Execute backup & restore drill (`PMS/ops/restore-drill.*`), confirm zero reconciliation mismatches, hold Go/No-Go meeting #1. |
| **T-0** | Freeze legacy entries; complete physical stock count; post opening stock; tie out `/api/v1/inventory/reconcile` (`0` mismatches); run `PMS/ops/smoke-test.*`. |
| **T+1 h** | Execute smoke transactions: 1 goods receipt (quarantine → QC pass), 1 transfer/putaway, 1 WO issue/output. |
| **T+14 d** | Two-week hypercare: daily stand-up, daily `/api/v1/inventory/reconcile` + `/api/v1/ops/health-summary` review, weekly `pg_stat_statements` slow-query audit & backup verification. |

## 2. UAT Scenario Sign-Off (U1–U10)
| # | Scenario | Status | Signed By | Date |
|---|---|---|---|---|
| U1 | Purchase order → goods receipt → incoming quarantine → QC release | | | |
| U2 | Putaway & internal warehouse movement | | | |
| U3 | Stock count & four-eyes adjustment approval | | | |
| U4 | Work order release, FEFO reserve, issue, consume, output, genealogy trace | | | |
| U5 | In-process/final QC with photo attachment, NCR disposition | | | |
| U6 | Finished-goods pallet loading verification, dispatch, receipt confirmation | | | |
| U7 | Offline mobile queue capture, reconnect drain, conflict/idempotency handling | | | |
| U8 | Factory/legal-entity isolation (404 out-of-scope), deactivated staff block | | | |
| U9 | Expiry issue guard + override audit, low-stock notification | | | |
| U10 | Recovery restore drill & zero-mismatch reconciliation | | | |

## 3. Go / No-Go Gate & Rollback Rule
- **Mandatory gates:** External pen-test complete (0 open high/critical findings), restore drill passed within 30 days, hardware & offline queue check signed, U1–U10 signed off, opening stock reconciled to 0 mismatches.
- **Point of no return:** Before the first real production transaction, rollback restores the pre-opening PITR backup and resumes legacy tracking. Once real factory transactions post to `inv.stock_ledger`, roll-forward corrections only (adjustments/reversals).
