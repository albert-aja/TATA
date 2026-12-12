# 10 — Operational Capabilities: Notifications, Reorder/Expiry, Returns & Recall, Downtime/OEE, Shop-floor Terminals

> Status: **Designed — awaiting approval.** Nothing here is built. Each capability is placed in a phase (doc 14); none is pulled into the current slice automatically. Date: 2026-12-12.
> Change types: **ADR** · **DOC** · **DB** · **BE** · **FE/MOB** · **CFG**.

## 1. Notifications

**Current state:** no notification module, tables or code (grep of `pms-backend` finds none). Doc 02 §2 lists "notifications" under cross-cutting without a design.

### 1.1 Decision — ADR-021 **[ADR]**
A `notification` module separates **event generation** from **delivery**. Business code publishes a domain event (existing in-process events or the outbox); the notification module subscribes, decides recipients and writes notification rows. Delivery (push, email) is a separate asynchronous worker. A failed delivery never affects a business transaction; the in-app row is written in a **separate transaction after commit** (or by an after-commit listener).

### 1.2 Model **[DB]**
```
notif.notification(id, recipient_id, type, severity[INFO|WARNING|CRITICAL], title, body, link_type, link_id,
                   factory_id NULL, dedup_key NULL, created_at, read_at NULL, expires_at,
                   UNIQUE(recipient_id, dedup_key))                       -- deduplication
notif.subscription(id, staff_profile_id, type, channel[IN_APP|PUSH|EMAIL], enabled, scope_type NULL, scope_id NULL)   -- preferences
notif.rule(id, type, recipient_rule[ROLE_AT_SCOPE|REQUESTER|NAMED], role_id/permission NULL, throttle_seconds, severity, active)  -- who gets what, data not code
notif.delivery(id, notification_id→, channel, status[PENDING|SENT|FAILED|SKIPPED], attempts, last_error, sent_at)
notif.device_token(id, staff_profile_id, platform, token, last_seen_at, active)  -- push only, deleted on logout/deactivation
```

### 1.3 Triggers (type codes) and phase

| Trigger | Type | Source event | Phase |
|---|---|---|---|
| Approval waiting / rejected / approved | `APPROVAL_*` | doc 09 | 2c (with approvals) |
| Event delivery failed / dead letter | `INTEGRATION_DEAD_LETTER` | outbox | 2c (cheap, uses existing `DEAD` status) |
| Low stock / reorder reached | `LOW_STOCK` | §2 job | 3 |
| Lot nearing expiry / expired | `LOT_EXPIRY_WARNING`, `LOT_EXPIRED` | §2 job | 3 |
| QC inspection failed | `QC_FAILED` | quality module | 4 |
| Material shortage for a work order | `WO_MATERIAL_SHORTAGE` | reservation | 3 |
| Work order completed / delayed | `WO_COMPLETED`, `WO_DELAYED` | work order | 3 |

### 1.4 Behaviour
- **Recipients:** role/permission at the location scope (for example every holder of `INV_VIEW` at warehouse W for low stock), resolved when the notification is created, filtered by the user's subscriptions.
- **Dedup and throttle:** `dedup_key` (type + subject + day) prevents repeats; a rule's `throttle_seconds` caps frequency; a condition that persists is re-notified only after a configured interval.
- **Read state and history:** `read_at`; list API `GET /api/v1/notifications?unread=true` paginated; history kept 90 days, then purged.
- **Channels:** in-app first (web bell + mobile list); push (FCM/APNs) for CRITICAL in Phase 3+; email only when a mail provider is chosen (deferred, doc 07 S-6). A push provider key is a deployment secret (doc 11 §4).
- **Scope safety:** a notification never carries data the recipient could not read; link targets re-check scope on open.

## 2. Reorder points and expiry processing

### 2.1 Current state (evidence)
`item.item_factory.reorder_point` and `safety_stock` exist (2a). Lots carry `expires_at`, shelf life derives expiry at receipt, status includes `EXPIRED` (04 §6, `LotSpec`). **No job acts on either**; the only scheduled task in the backend is the outbox dispatcher. Nothing blocks issuing an expired lot yet (no issue flow exists).

### 2.2 Reorder (replenishment signal) — design
- **Evaluated level:** `available = qty_on_hand − qty_reserved`, summed over the item's **base UoM across the factory's RAW/PACKAGING warehouses**, in classes `RAW` and `PACKAGING` (FG replenishment belongs to production planning). Quarantined and rejected stock is excluded.
- **Threshold location:** per item per factory (`item_factory`, already exists). Per-warehouse thresholds are a later refinement; the design keeps the key `(item, factory)` and allows an optional `warehouse_id` column.
- **Pending supply:** open PO quantity not yet received may be shown beside the signal but does not change the trigger by default (config flag `count_open_po`).
- **Output:** a daily job writes `inv.replenishment_signal(item_id, factory_id, available, reorder_point, safety_stock, suggested_qty, status[OPEN|ACKNOWLEDGED|ORDERED|CLOSED], created_at)` and raises `LOW_STOCK`. A signal is a **suggestion only**. Phase 3+ may convert it into a draft PO or a production request after review (explicit user action); it never creates documents by itself.
- **Not in scope:** forecasting, MRP, min/max optimisation (future, doc 14 D).

### 2.3 Expiry — design
| Topic | Rule |
|---|---|
| Expiry date | `inv.lot.expires_at` (required when the item's `lot_policy.expiry_required`) |
| Warning period | Configurable per item (`lot_policy.warn_days`, default 30) and per category; stored in policy JSON |
| Scheduled process | Daily job at the factory's local early morning: lots with stock where `expires_at < today` get `status = EXPIRED`; lots within the warning window raise `LOT_EXPIRY_WARNING` once per lot per period |
| **Status vs quantity** | Expiry changes **status only**. Quantities are **not** modified. Writing off or scrapping expired stock is a separate, explicit, approved movement (adjustment or scrap document) with a reason code. This is the rule the requirements ask for |
| Issue/consume guard | `InventoryPostingService` rejects issue, consume, transfer-out for dispatch and shipment of `EXPIRED` lots with `LOT_EXPIRED`, unless the caller holds `INV_EXPIRED_OVERRIDE` at that scope **and** gives a reason; each override is audited and notified. Receiving an already-expired lot is rejected at receipt |
| Audit | Status change writes ledger-independent audit rows (`LOT_EXPIRED`, actor = system job) with the previous status |
| Re-test / extension | A QC re-test may extend `expires_at` through a quality-owned command with approval (Phase 4), never by editing the lot directly |
| Idempotent job | Re-running a day's job changes nothing the second time; job runs are logged |

## 3. Returns and recall

### 3.1 Current state
Genealogy (issue/consume + output linked by work order) and forward/backward trace are designed (04 §8), not built. Serial and lot tables exist (2b). NCR disposition has `RETURN_TO_SUPPLIER` (04 §9). No return documents, no recall concept.

### 3.2 Principle
Returns and recalls are **documents that move stock through the posting service**, using the same lot/serial/pallet references. No special inventory model is needed; the genealogy must stay complete. Nothing in these designs requires changing `inv.lot`, `inv.serial_unit` or the ledger.

### 3.3 Supplier return **[DB]**
```
proc.supplier_return(id, no, factory_id, warehouse_id, supplier_id, goods_receipt_id NULL, po_id NULL,
                     status[DRAFT|SUBMITTED|APPROVED|DISPATCHED|CLOSED|CANCELLED], reason_code, note, command_id UNIQUE)
proc.supplier_return_line(id, return_id→, receipt_line_id NULL, item_id, lot_id, qty, uom, disposition[RETURN|CREDIT_ONLY|REPLACE], ledger_id)
proc.supplier_return_serial(return_line_id→, serial_unit_id→)
```
Flow: reference the receipt line → choose lot (and serials) → approval (doc 09) → post a `RETURN_TO_SUPPLIER` movement (stock leaves, class `RETURN_OUT` or direct dispatch) → closed on confirmation. No credit-note or financial effect (A5).

### 3.4 Store/customer return (factory side; the SMS side is SMS's own)
```
inv.return_receipt(id, no, factory_id, warehouse_id, source_type[SHIPMENT|SALE_REF|UNKNOWN], source_ref, status, reason_code, command_id UNIQUE)
inv.return_receipt_line(id, receipt_id→, item_id, lot_id NULL, serial_unit_id NULL, qty, original_shipment_line_ref NULL,
                        disposition[RESTOCK|QUARANTINE|REPAIR|DISPOSE], inspected_by, ledger_id)
```
Goods first land in a **QUARANTINE** state; disposition (restock, repair, quarantine, dispose) is decided by inspection; original serial/lot/pallet references are preserved from the shipment line. `SALE_REF` is a free reference (SMS owns sales); a link to SMS appears only in the integration phase.

### 3.5 Recall **[DB]**
```
qc.recall(id, no, factory_id NULL, status[OPEN|ACTION_IN_PROGRESS|CLOSED], reason, severity, scope_description,
          opened_by, opened_at, closed_at, approval_request_id)
qc.recall_subject(id, recall_id→, subject_type[LOT|SERIAL|PALLET], subject_id)          -- what is affected
qc.recall_finding(id, recall_id→, location_type[WAREHOUSE|SHIPMENT|STORE_REF|WO], location_id, item_id, lot_id, qty, status[FOUND|QUARANTINED|RETURNED|REPLACED|DISPOSED], action_doc_type, action_doc_id)
qc.recall_log(id, recall_id→, at, actor_id, event, note)                                 -- append-only audit trail
```
Workflow (future, Phase 4/5): open recall with subjects (affected lots/serials) → system runs **forward trace** (finished goods made from affected lots, their pallets and shipments, receiving destinations) → stock found is quarantined by status move → returns/replacements/disposal recorded through the documents above → controlled release needs approval → close with full audit. Destinations outside PMS (stores) appear through shipment references and, when integrated, through `sms.*` events; before that they are listed for manual follow-up.

**Foundations required earlier (cheap):** keep `source_doc_type/id` and `correlation_id` complete on every ledger row; keep serial links; ensure the trace query reads only ledger and document tables (tested in Phase 3). Phase 3 acceptance includes "trace from a raw-material lot to every shipment" even though recall UI comes later.

## 4. Downtime and OEE-lite

### 4.1 Current state
Doc 05 Phase 5 lists "OEE-lite" in reporting. The data model (04 §3, §8) has workstations with `capacity_per_hour`, work-order operations with planned and actual minutes, outputs and scrap — but **no shift calendar, no downtime events and no ideal cycle time**. OEE cannot be computed truthfully from that.

### 4.2 Foundation data model (build with Phase 3 execution) **[DB]**
```
org.shift(id, factory_id, code, name, start_time, end_time, active)                      -- local time of the factory
org.shift_calendar(id, factory_id, date, shift_id, planned_minutes, is_working_day, note)  -- planned production time (holidays, overtime)
org.workstation_shift(workstation_id, shift_id, active)
wo.downtime_event(id, workstation_id, wo_operation_id NULL, started_at, ended_at NULL, category_id, reason_note,
                  planned bool, reported_by, command_id UNIQUE)
wo.downtime_category(id, code, name, planned bool, counts_against_availability bool)
rtg.routing_operation.ideal_cycle_seconds (column)   -- performance baseline (ideal, not average); fall back to run_min_per_unit only if marked as ideal
```
Output good/rejected counts already come from `wo.wo_output` and `wo_scrap`/QC.

### 4.3 Computation (Phase 5 reporting; later for analytics)
- **Availability** = run time ÷ planned production time, where run time = planned time − unplanned downtime (planned downtime does not reduce availability when `counts_against_availability = false`).
- **Performance** = (ideal cycle time × total count) ÷ run time.
- **Quality** = good count ÷ total count.
- **OEE** = A × P × Q.
- **Guards (anti-misleading rule):** the report shows a figure only for a (workstation, period) that has shift calendar coverage, an ideal cycle time, and no unreported gap larger than a configurable threshold; otherwise it displays "insufficient data" with the reason. Terms are never mixed with "capacity utilisation".
- **Phasing:** data capture (shift calendar, downtime reporting on web/tablet/mobile) ships with Phase 3 so that history exists when Phase 5 reports; "OEE-lite" report is Phase 5; advanced analytics (loss trees, MTBF, target tracking) are future.

## 5. Shop-floor terminals

### 5.1 Assessment
Use cases (workstation dashboard, work-order status, operator reporting, QC inspection, downtime reporting, progress, material consumption) are the same business operations as the mobile flows, on a bigger screen, often shared by several operators, with continuous power and usually Wi-Fi.

**Recommendation — ADR-022 [ADR]:** do **not** build a separate station application. Add a responsive **Station mode** to `pms-web` (tablet/kiosk layout of a few task screens, large touch targets, no admin chrome), reusing the same backend APIs and business logic. Use `pms-mobile` (Flutter) on rugged tablets only where scanning or offline operation is required at the station. Decision rule: connectivity at the station is reliable → Station mode on web; connectivity is not reliable or hardware scanner needed → mobile app on a tablet.

### 5.2 Design points
| Topic | Design |
|---|---|
| Shared device authentication | A device registers once as a **station device** (`org.station_device(id, workstation_id, name, status)`), approved by an admin. The device itself holds **no staff permissions** |
| Operator identification | Operator signs in at the station with badge scan (QR/barcode) plus PIN, or normal login. The operator's own staff profile and grants drive every call (audit shows the person, not the station). Badge IDs are separate from the Supabase identity and map to a staff profile (`iam.staff_badge`) |
| Station assignment | Device bound to one workstation (or a list); screens show that workstation's operations; operations of other workstations are not shown (scope: `WORKSTATION` is a UI filter, the server scope remains factory/warehouse) |
| Session timeout | Operator session auto-locks after N minutes idle (default 5) and ends at shift change; a station-level session is read-only (dashboard) until an operator signs in |
| Permission boundaries | Station mode never shows admin pages; server checks are identical to any other client; no permission is ever granted by "being on a station" |
| Network interruption | Web Station mode: show offline banner, queue is **not** supported in the browser v1 — critical entries (consumption, output) are blocked with a clear message; stations without reliable Wi-Fi use the mobile app (offline queue) instead |
| Security | Kiosk browser lock-down (MDM or OS kiosk mode), no URL bar, auto-update; device certificate or IP allow-list optional |

Phase: Station mode in Phase 3 (with execution screens), badge login default in doc 07 S-12.
