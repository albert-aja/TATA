# 09 — Shared Approval Foundation

> Status: **Designed — awaiting approval** · Date: 2026-12-12 · Change types: **ADR** · **DOC** · **DB** · **BE** · **FE/MOB**.

## 1. Current state (evidence, re-verified against `main` at `5eb0a9b`)

| Document | Approval today | Where |
|---|---|---|
| Stock adjustment (2b) | DRAFT → SUBMITTED → POSTED / REJECTED / CANCELLED; approver can never be the submitter; approval posts stock atomically; `INV_ADJUST_APPROVE` per warehouse scope | `AdjustmentService` |
| Purchase order (2c-1) | submit / approve / reject / cancel / close; `PROC_APPROVE` | `PurchaseOrderService` |
| BOM versions (3a) | DRAFT → IN_REVIEW → APPROVED → SUPERSEDED/RETIRED; approver is never the submitter; approved versions are frozen; `BOM_APPROVE` at ORG scope | `BomService` |
| Routing versions (3b) | Same lifecycle as BOM versions | `RoutingService` |
| Work orders (3c) | Approval references exist in the service; not fully read in this review | `WorkOrderService` |
| NCR, intercompany dispatch | Designed only (04 §9; 02 §8.1) | — |

So at least **four separate hand-written implementations** now exist, each repeating the four-eyes rule, history and status handling. BOM and routing were built before the shared foundation, so the earlier plan (prove the foundation on one new document first) no longer fits: the foundation must be **extracted from working code** and the existing modules migrated.

## 2. Decision — ADR-020 **[ADR]**

One small shared module `approval` owns the **approval lifecycle**; each business module owns its **document rules and state machine**. The approval module does not execute business effects.

- A document type registers an **approval policy**. When the document is submitted, its module asks `ApprovalService.request(...)`. When the request reaches a final outcome, the approval module calls back the document's module through a small interface (`ApprovalOutcomeHandler`: `onApproved(documentId)`, `onRejected(documentId, reason)`, `onCancelled(documentId)`), **inside the same transaction**. The module then performs its own effect (for example posting an adjustment).
- Business validation (is the stock sufficient, is the BOM complete) stays in the module and runs at **submit time and again at final approval**.
- **Not built:** a general workflow engine, visual designers, arbitrary scripting, escalation timers (later), delegation chains (later).
- Not a rewrite of what works: the existing implementations keep their behaviour and tests. They migrate in the order in §7 behind facades, only after the shared service is proven. **Rule from now on: no new approval logic is written inside a business module** (a sixth copy would make the migration harder); a new document that needs approval waits for the shared service or uses the same lifecycle shape (status, reason, history, four-eyes) so migration is mechanical.

## 3. Concepts **[DB]**

```
approval.policy(id, doc_type, name, version, status[DRAFT|ACTIVE|RETIRED],
                scope_type[ORG|LEGAL_ENTITY|FACTORY|WAREHOUSE], scope_id NULL, valid_from, valid_to)
approval.policy_step(id, policy_id→, step_no, name,
                     mode[SEQUENTIAL|PARALLEL_ALL|PARALLEL_ANY],     -- how approvers of ONE step combine
                     approver_permission,                            -- e.g. INV_ADJUST_APPROVE
                     approver_scope_rule[DOCUMENT_LOCATION|ORG|NAMED],
                     min_approvals int DEFAULT 1,
                     condition jsonb NULL)                           -- when this step applies, e.g. {"metric":"qty_abs","gte":1000} or {"metric":"amount","gte":50000000}
approval.policy_step_approver(step_id→, staff_profile_id NULL, role_id NULL)   -- only for approver_scope_rule = NAMED
approval.request(id, policy_id, policy_version, doc_type, doc_id, doc_no, factory_id, warehouse_id NULL,
                 requested_by, requested_at, status[PENDING|APPROVED|REJECTED|CANCELLED|SUPERSEDED],
                 current_step_no, metrics jsonb /*snapshot used by conditions: amount, qty, etc.*/, resolution_note, resolved_at,
                 command_id uuid UNIQUE)                              -- idempotency (doc 08)
approval.request_step(id, request_id→, step_no, status[WAITING|ACTIVE|APPROVED|REJECTED|SKIPPED], activated_at, completed_at)
approval.decision(id, request_step_id→, decided_by, decision[APPROVE|REJECT], reason, decided_at, via[WEB|MOBILE], command_id uuid UNIQUE)
approval.history(id, request_id→, at, actor_id, event[SUBMITTED|STEP_ACTIVATED|APPROVED|REJECTED|CANCELLED|RESUBMITTED|SUPERSEDED|POLICY_CHANGED], note, before jsonb, after jsonb)  -- append-only
```
Rules:
- The **policy version is frozen on the request**. Changing a policy never alters requests in flight.
- `condition` is a small closed set (`qty_abs`, `amount`, `item_kind`, `transfer_type`, comparison operators); no free-form code.
- A step whose condition is false is `SKIPPED` and recorded as such.
- No policy for a document type means "submit equals final" only if the type is configured that way; the default for stock-affecting documents is **at least one approver who is not the submitter**.

## 4. Behaviour

| Topic | Rule |
|---|---|
| Sequential / parallel | Steps run in order. Inside a step, `PARALLEL_ALL` needs every named approver, `PARALLEL_ANY` needs `min_approvals`. Parallel steps *across* policy steps are not supported (YAGNI) |
| Who may approve | Holds `approver_permission` **at a scope covering the document's location** (or ORG scope for ORG-wide rules). Checked at decision time, against current grants |
| Four-eyes | The requester can never decide any step on their own request. A person who already approved an earlier step cannot approve a later step of the same request unless the policy sets `allow_same_approver = true` (off by default) |
| Thresholds | Evaluated at submit against the document's `metrics` snapshot. If a resubmission changes the metrics, the policy is re-evaluated |
| Rejection | Mandatory reason. Request becomes REJECTED; the document returns to its editable state (for example adjustment back to DRAFT with the reason shown) |
| Cancellation | Requester, or a user with the module's manage permission, may cancel while PENDING. Stock effects can only be reversed by new documents |
| Resubmission | A rejected or cancelled document is resubmitted as a **new request** linked to the previous one (`SUPERSEDED` link in history) |
| Status transitions | Document statuses stay in the module's state machine. The approval request has its own status. Document `SUBMITTED` ⇔ request `PENDING`; document `APPROVED/POSTED` only after request `APPROVED` |
| Audit | Every transition writes `approval.history` and the normal `audit.audit_log` row in the same transaction. Cross-location approvals (approver at a different location than the requester) are flagged |
| Notifications | `approval.requested`, `approval.rejected`, `approval.approved` events feed doc 10 §1 (in-app first). The notification failing never affects the decision |

## 5. API contract **[BE]**

Common resource, module-independent. All writes follow doc 08 §1 (`Idempotency-Key` mandatory on decisions).

| Method and path | Purpose | Permission |
|---|---|---|
| `GET /api/v1/approvals/inbox?status=PENDING` | Requests waiting for me (my permission, my scope), paginated | any approver |
| `GET /api/v1/approvals/{id}` | Request with steps, decisions, history | requester, approvers, `APPROVAL_VIEW` |
| `GET /api/v1/approvals?docType=&docId=` | Request(s) of a document | document view permission |
| `POST /api/v1/approvals/{id}/approve` `{note?}` | Approve the active step | step permission + scope |
| `POST /api/v1/approvals/{id}/reject` `{reason}` | Reject (reason required) | same |
| `POST /api/v1/approvals/{id}/cancel` | Cancel while pending | requester or manager |
| `GET/POST/PUT /api/v1/approval-policies` | Manage policies (versioned) | `APPROVAL_POLICY_MANAGE`, ORG scope |

The module's existing endpoints (`/adjustments/{id}/submit`, `/approve`, `/reject`) remain as **thin facades** for one release, so web and mobile need no breaking change; they call the shared service.

## 6. Document integration approach

1. The module registers `ApprovalOutcomeHandler` for its `doc_type` (a Spring bean with `supports(docType)`).
2. `submit` validates the document, builds `metrics`, calls `ApprovalService.request(docType, docId, metrics, locationScope, commandId)`.
3. On final approval the handler runs the module's effect inside the same transaction (adjustment: post; PO: mark APPROVED; BOM version: mark APPROVED and freeze).
4. ArchUnit rules: the approval module depends on nothing business; business modules depend only on its public interface; no module reads `approval.*` tables directly.

## 7. Authorization, audit and phases

Permissions (new): `APPROVAL_VIEW`, `APPROVAL_POLICY_MANAGE`; the existing per-document approver permissions (`INV_ADJUST_APPROVE`, `PROC_APPROVE`, later `BOM_APPROVE`, `QC_NCR_APPROVE`, `SHIPMENT_INTERCOMPANY_DISPATCH`) are used as `approver_permission` values. Negative tests: out-of-scope approver gets 404; submitter cannot approve; revoked permission cannot approve; policy change does not affect an open request.

| Step | Content | When |
|---|---|---|
| A1 | **Extract**: read the existing approval code of adjustments, POs, BOM and routing; write down what is common and what differs (separation of duty, scope rule, reason, frozen versions); implement tables, service, handler interface, inbox API and tests from that | next (before any new approval-bearing document) |
| A2 | Migrate **stock adjustments and POs** (stock-affecting, simplest lifecycle); facades keep the old URLs; map existing submitted documents to requests | after A1 |
| A3 | Migrate **BOM and routing versions** (frozen-version rules stay in the modules; only the approval lifecycle moves) | after A2 |
| A4 | Work-order release (if it needs approval), NCR / QC disposition | Phase 4 |
| A5 | Intercompany dispatch acknowledgement | Phase 5 |
| A6 | Web inbox page; mobile approvals list (read plus approve/reject) | with A1/A2 |
| Later | Escalation timers, delegation, substitute approvers | not scheduled |

Acceptance for A1/A2: a policy with two steps (amount threshold on the second) approves, rejects, cancels and resubmits correctly; history is complete; four-eyes and scope tests pass; **every existing approval test of the migrated modules still passes through the facades**; no migrated module contains approval-state logic.

## 8. Implementation Status (2026-12-15)

- **Implemented (`V29__approval_foundation.sql`, `com.pms.approval`, `PMS/pms-web`, `PMS/pms-mobile`):**
  - Core engine, append-only `approval.history` trigger, condition evaluator, versioned policy management (`/api/v1/approval-policies`), approval inbox & decisions (`/api/v1/approvals/*` with mandatory `Idempotency-Key`), `APPROVAL_VIEW` + `APPROVAL_POLICY_MANAGE`, ArchUnit rules, and `ApprovalOwnershipTest`.
  - Migrated behind thin REST facades with seeded active v1 default policies: `ADJUSTMENT`, `PURCHASE_ORDER`, `BOM_VERSION`, `ROUTING_VERSION`, and `STOCK_COUNT`.
  - Web Inbox + Policy Builder (`/approvals`) and Mobile Inbox with offline `CommandQueue` fallback (`approval.approve`, `approval.reject`) delivered and unit/widget tested.
  - Remaining optional migrations for secondary doc types (`SUPPLIER_RETURN`, `QC_NCR`, `STANDARD_COST`, `PRODUCTION_COST`, intercompany `SHIPMENT` ack) and later enhancements (delegation, SLA reminders) can plug directly into `ApprovalOutcomeHandler`.
