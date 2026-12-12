# 08 — Platform Standards: Idempotency, API Conventions, Events, Offline Conflicts

> Status: **Designed — awaiting approval** · Date: 2026-12-12 · Supersedes the one-line rule in 04 §1 item 5 (kept, now points here). Verified against the code on `main` and branch `feat/pms-phase2c1-procurement-receiving` (see §1.1).
> Change type key: **ADR** architectural decision · **DOC** documentation · **DB** schema · **BE** backend · **FE/MOB** web/mobile · **CFG** deployment/config.

## 1. Idempotency

### 1.1 What the code does today (evidence)

| Area | State | Evidence |
|---|---|---|
| Ledger posting | Idempotent by natural key `(source_doc_type, source_doc_id, source_line_id, movement_kind)`; duplicate returns the original with `duplicate = true` | `InventoryPostingService`, `V6__inventory_core.sql` |
| Goods receipt, purchase order, pallets, putaway, work-order execution (merged on `main`) | Canonical header **`Idempotency-Key`** (UUID). Optional on creates that move no stock, **mandatory (400 without it) on stock-changing calls** (putaway complete, issue, return, consume, scrap, output, goods-receipt post). Per-document `command_id` unique columns; transaction-scoped advisory lock keyed by operation and key; goods receipt returns 409 on reuse for a different request | `platform/idempotency/Idempotency.java`, `procurement/`, `inventory/PalletController`, `PutawayController`, `wo/WorkOrderExecutionController` |
| Stock adjustments (2b, merged) | **Still no key.** Create, submit, approve, reject, cancel are not replay-safe at HTTP level. Approve posts stock; the ledger natural key prevents a double posting, but a repeated approve returns an error instead of the original result | `AdjustmentController`, `AdjustmentService` |
| Mobile app (2d shell) | Sends `Idempotency-Key` header and `commandId` body field on `POST /adjustments`; the backend ignores both | `pms-mobile/lib/core/network/pms_api.dart` |
| Existing key check | Goods receipt compares only warehouse, PO and creator, **not the full payload**. `wo/Idempotency.java` is a second copy of the helper in `platform/idempotency` | `GoodsReceiptService.create`, `wo/Idempotency.java` |
| Response replay | Rebuilds the response from the stored document and adds `duplicate = true`. No stored response | same |
| Retention | None (columns live as long as the document) | |

Conclusion: the direction is right and mostly built; the standard is followed by new code. What remains is the shared service (merge the two helper copies), the full-payload fingerprint, stored-response replay, retention, and the **adjustments retrofit**. This section standardises it and closes those gaps; it does **not** replace the existing per-document pattern.

### 1.2 Decision — ADR-019 (revised) **[ADR][DOC]**

1. **Canonical mechanism: HTTP header `Idempotency-Key: <UUID v4>`.** Not a body field. One way only.
2. **Mobile mapping:** the mobile `command_id` **is** the header value (same UUID, generated once when the command is queued, reused on every retry). The server stores it in `command_id` columns and in `inv.stock_ledger.command_id`. The body never carries it.
3. **Uniqueness scope:** `(operation, key)`. `operation` is a stable code per endpoint (for example `grn.post`, `adjustment.approve`), not the URL. Organization is implicit (one organization per deployment, ADR-001); a future multi-organization deployment adds `organization_id` to the unique key by migration. A key used by a **different principal** is rejected (409).
4. **Request fingerprint:** SHA-256 over the canonical request: `operation`, path variables, principal id, and the JSON body with sorted keys and numbers normalised (`1.0` equals `1.00`). Same key, same fingerprint: replay. Same key, different fingerprint: `409 IDEMPOTENCY_KEY_REUSED`.
5. **Concurrency:** requests with the same `(operation, key)` serialise on a transaction-scoped advisory lock (as in the merged goods-receipt code). The second request waits, then sees the first one's committed result and replays it. No in-progress state is ever committed: the business change and the key record commit **in the same transaction**, so a crash rolls both back and a retry runs fresh.
6. **Replay:** return the **stored status and body** of the original success, plus header `Idempotency-Replayed: true`. The existing body flag `duplicate = true` stays for clients already using it.
7. **Failures:** only **committed successes** are recorded. A 4xx (validation, business rule) or 5xx rolled back nothing durable, so the same key may be retried: the server re-evaluates. Clients must not retry non-retryable 4xx (see §4); if the user resubmits after fixing the input, the client creates a **new** key.
8. **Retention:** key records are kept **90 days**, then purged by a nightly job. Document-level `command_id` columns and ledger `command_id` are permanent. Mobile queue maximum age is **14 days** (older commands need operator review before sending), so a key never outlives its record in normal operation. After purge, the ledger natural key still blocks double stock effect.
9. **Defence in depth:** the ledger natural key stays. Idempotency is enforced **server-side**; clients cannot be trusted to retry politely.
10. **Which pattern where:**
    - *Document-bound* (existing pattern): operations that create or post exactly one document keep a unique `command_id` column on that document. No rewrite.
    - *Generic*: every other operation uses the central table in §1.5 through one shared `IdempotencyService`. New code never invents a third pattern.

### 1.3 HTTP contract **[DOC][BE]**

| Item | Rule |
|---|---|
| Request header | `Idempotency-Key: 3f1c2a9e-…` (UUID v4). Max one per request |
| Missing key, stock-affecting op | `400 IDEMPOTENCY_KEY_REQUIRED` |
| Malformed key | `400 IDEMPOTENCY_KEY_INVALID` |
| Replay of a success | Original status and body, header `Idempotency-Replayed: true`. A create that was `201` replays as `201` (the existing code returns `200` with `duplicate = true`; align to the original status on migration) |
| Same key, different payload or principal | `409 IDEMPOTENCY_KEY_REUSED` |
| Concurrent duplicate | Waits (lock), then replay. Lock wait over 10 s returns `409 IDEMPOTENCY_IN_PROGRESS` with `Retry-After: 2`; the client retries with the same key |
| Safe methods (`GET`) | Ignore the key |

### 1.4 Endpoint inventory and required protection **[BE]**

`M` = mandatory key (stock effect or irreversible side effect). `D` = key honoured and optional from web, **mandatory from mobile** (creates a business document). `S` = state transition; protected by the status guard, and a repeated identical transition by the same actor returns the current state (200) instead of an error. `—` = master data / admin, protected by unique business codes; key optional.

| Endpoint | Class | Today |
|---|---|---|
| `POST /adjustments` | D | no key |
| `POST /adjustments/{id}/submit` | S | no key |
| `POST /adjustments/{id}/approve` (posts stock) | **M** | no key |
| `POST /adjustments/{id}/reject`, `/cancel` | S | no key |
| `POST /goods-receipts` | D | key (merged) |
| `POST /goods-receipts/{id}/post` | **M** | key mandatory (merged) |
| `POST /goods-receipts/{id}/cancel` | S | no key |
| `POST /purchase-orders` | D | key (merged) |
| `POST /purchase-orders/{id}/submit`, `/approve`, `/reject`, `/cancel`, `/close` | S (`approve` also **M** when it triggers anything outbound later) | no key |
| `POST /suppliers`, `/items`, `/uoms`, `/factories`, staff, grants, … | — | not needed |
| `PUT /pallets/{id}/contents`, `POST /pallets/{id}/close`, `/reopen`, `/labels` | S / D | pallet create and label accept the key; contents, close and reopen do not (state guard only) — **review whether `contents` needs it** |
| `POST /putaway-tasks` (create), `/complete` | D, **M** | create honours the key; complete **requires** it (built) |
| **Planned:** internal transfer post, stock count post | **M** | build with the key (2c-3) |
| `POST /work-orders/{id}/issues`, `/returns`, `/consumptions`, `/scraps`, `/outputs`, `/complete` | **M** | key required on the stock-changing calls (built). Work-order `release`, `hold`, `resume`, `cancel` are state transitions (S) without a key |
| **Planned:** shipment dispatch, shipment receipt, reconciliation actions | **M** | Phase 5/6 |
| **Planned:** return-to-supplier, customer return, recall quarantine/release | **M** | see 10 |
| **Planned:** opening balance post, bulk import commit | **M** | see 12 |

### 1.5 Database proposal **[DB]**

```
platform.idempotency_key(
  id              uuid PK,
  operation       varchar(60)  NOT NULL,         -- e.g. 'adjustment.approve'
  idem_key        uuid         NOT NULL,
  principal_id    uuid         NOT NULL,         -- staff_profile id
  fingerprint     char(64)     NOT NULL,         -- hex SHA-256
  response_status smallint     NOT NULL,
  response_body   jsonb,                          -- NULL for 204
  resource_type   varchar(40),  resource_id uuid, -- for support and audit
  created_at      timestamptz  NOT NULL,
  expires_at      timestamptz  NOT NULL,          -- created_at + 90 days
  UNIQUE (operation, idem_key)
)
INDEX (expires_at)   -- nightly purge
```
Written in the **same transaction** as the business change. Response bodies must not contain secrets (none do today). The purge job is the second scheduled job in the platform (after the outbox dispatcher) and must be idempotent.

### 1.6 Migration plan for existing operations **[BE]**

1. Add `IdempotencyService` (lock + lookup + fingerprint + store) in `platform`; unit tests first. Wrap controller methods through one `@Idempotent("operation.code")` annotation or an explicit call, whichever fits the existing style; do not touch 2c1 document-bound logic.
2. Retrofit **adjustments** (`create` D, `approve` M, other transitions S). `approve` is first: it is the only merged endpoint that changes stock without a key.
3. Add full-payload fingerprint to the existing create endpoints (goods receipt, PO, pallets, putaway) (today only warehouse, PO and creator are compared). Align replay status to the original.
4. Apply to every new 2c endpoint from §1.4 as it is built; the PR checklist includes "idempotency class and test".
5. Mobile: nothing to change (already sends the header). Remove the unused `commandId` body field from `createAdjustmentDraft` once the backend honours the header.
6. Web: generate a key per user action only for `D`/`M` calls; a double-clicked button reuses the same key.
7. Add the nightly purge and a `/actuator` counter for replays and mismatches.

Backward compatibility: web clients that send no key keep working on `D` and `S` endpoints; `M` endpoints become strict only when the web client sends keys (same release).

### 1.7 Test requirements

- Same key and payload twice: one document, one ledger posting, second call returns original status and body with `Idempotency-Replayed: true`.
- Same key, different payload: `409 IDEMPOTENCY_KEY_REUSED`, nothing changed.
- Same key, different principal: `409`.
- **Concurrent**: 20 parallel identical requests produce one posting and 19 replays (Testcontainers).
- Missing key on `M`: `400`; on `D` from web: allowed.
- Failure not recorded: a request rejected with 422 can be retried with the same key after the state changes.
- Crash safety: a failure after the business write but before commit leaves no key row (single transaction).
- Expired key: after purge, a replay does not double-post stock (ledger natural key holds).
- Isolation: a key from user A in factory A cannot reveal a response to user B.

## 2. API conventions **[ADR][DOC][BE]**

What exists: bare JSON arrays on list endpoints, no pagination, an `ApiError(timestamp, status, error, message, path)` body, `/api/v1` prefix, CORS allow-list. Not present: pagination, sorting, machine-readable error codes, field-level validation errors, request correlation id at the HTTP edge, rate limiting.

| Topic | Standard |
|---|---|
| **Versioning** | URL prefix `/api/v1`. Additive changes (new optional fields, new endpoints) stay in v1. Breaking change = `/api/v2`, old version supported at least 6 months after the new one ships. Clients send `X-App-Version` and `X-App-Platform`; the server may answer `426 UPGRADE_REQUIRED` (see §4.4) |
| **Pagination** | Query `page` (0-based, default 0) and `size` (default 50, max 200). **Body stays a bare array** (no breaking change for existing web and mobile); total in header `X-Total-Count`. Append-only large lists (ledger, audit) use **keyset**: `limit` and `after=<opaque cursor>`; next cursor in header `X-Next-Cursor`. Every list endpoint that can grow without bound must paginate; unbounded lists are a defect |
| **Filtering** | Explicit named query parameters (`warehouseId`, `status`, `from`, `to`). Text search is `q`. No free-form filter language. Dates are ISO-8601 UTC instants; date-only parameters name the zone (factory time zone) |
| **Sorting** | `sort=field,asc|desc`, repeatable, whitelist per endpoint; default sort stated in the endpoint docs |
| **Error body** | Keep existing fields and add: `code` (stable machine code, `UPPER_SNAKE`), `correlationId`, `fieldErrors: [{field, code, message}]` for validation, `retryable: boolean`, `details` (object, optional). Example below |
| **Status codes** | 400 malformed/validation, 401 unauthenticated or non-staff token, 403 authenticated but lacks the permission at any scope, **404 for out-of-scope data (never 403, no existence leaks)**, 409 conflict/idempotency/optimistic lock, 422 business-rule violation, 426 upgrade required, 429 rate limited, 5xx server |
| **Correlation id** | Accept `X-Correlation-Id` (UUID) or generate; echo it in the response header, error body, logs (MDC), audit rows and outbox events (`correlation_id` already exists on documents and events) |
| **Rate limiting** | At the reverse proxy (nginx), not in application code: per-IP limits on the API, tighter on authentication-adjacent paths, higher for mobile sync. Initial limits in doc 11 §1. App-level limiting only if a measured need appears |
| **Auth failures** | 401 body uses the same error shape; the 401 for "valid token, no active staff profile" uses code `NOT_A_PMS_STAFF` |
| **Permissions in OpenAPI** | Each operation documents required permission and scope level; springdoc annotations reviewed in the PR checklist |

Error example:
```json
{ "timestamp": "2026-12-12T08:30:00Z", "status": 422, "error": "Unprocessable Entity",
  "code": "INSUFFICIENT_STOCK", "message": "Not enough RM-001 in bin A-01-02",
  "path": "/api/v1/transfers/9f2…/post", "correlationId": "6d0c…", "retryable": false,
  "details": { "itemCode": "RM-001", "available": "4.0000", "requested": "10.0000" } }
```
Migration: adding fields to `ApiError` is additive; `code` and `fieldErrors` are added handler by handler, starting with the business rules mobile must distinguish (§4.2). **[BE]**

## 3. Event and integration foundations **[ADR][DOC][CFG]**

### 3.1 What exists (evidence) and what Phase 0 promised

Exists in PMS (dormant, `pms.integration.enabled=false`): `integ.outbox_event`, `integ.inbox_event`, `OutboxService.publish` (atomic with the business change), `InboxService.processOnce` (idempotent consumer), `OutboxDispatcher` (poll every 5 s; retries 30 s, 2 min, 10 min, 1 h; the fifth failure marks `DEAD`), no transport (`OutboxSender` has no implementation). Not present: a published event catalogue in `contracts/`, an envelope schema, replay tooling, delivery log table in use, CI contract validation. `contracts/` holds only a README.

Phase 0 items and their re-scoped status:

| Phase 0 promise | Status | Action |
|---|---|---|
| Event envelope schema | **Done in this change** (`contracts/events/envelope.schema.json`) | Needs approval |
| Shipment event schemas (draft) | **Re-scoped to Phase 5** with the shipment design (doc 03 §5 is the catalogue). Reason: schemas written before the shipment document exists would be guessed | Draft in Phase 5 |
| CI skeleton for contracts | **Re-scoped to Phase 2c (CI foundation, roadmap A6)**: one job that validates schema files with a JSON Schema meta-validator | Build with CI foundation |
| PMS repo folders with README/CI skeletons | Folders done; CI missing | Same CI task |

### 3.2 Envelope

Required fields (JSON Schema in `contracts/events/envelope.schema.json`):

| Field | Meaning |
|---|---|
| `eventId` | UUID, unique per event, the consumer's idempotency key |
| `eventType` | `<domain>.<aggregate>.<past-tense-verb>`, lowercase dot-separated, e.g. `pms.shipment.dispatched` |
| `eventVersion` | Integer major version of the payload (`1`) |
| `occurredAt` | Business time, ISO-8601 UTC |
| `producer` | `{ system: "pms"\|"sms", instance, version }` |
| `organizationId` | Organization context |
| `legalEntityId` (optional) | Legal entity context when relevant |
| `correlationId` | Same id as the originating HTTP request or business process |
| `causationId` (optional) | `eventId` or `commandId` that caused this event |
| `aggregate` | `{ type, id, version }` |
| `payload` | Event-specific object, schema referenced by `eventType` + `eventVersion` |

### 3.3 Rules

- **Naming:** `pms.*` events are produced by PMS, `sms.*` by SMS. Past tense (`dispatched`, `received`, not `dispatch`). Never name an event after the consumer.
- **Versioning:** additive change (new optional field) keeps the version. Removing or changing the meaning of a field = new `eventVersion`; producer publishes both versions during a deprecation window of at least 6 months. Consumers must ignore unknown fields.
- **Delivery:** at-least-once. Producer writes the outbox row in the business transaction (**outbox pattern**). Consumers record `eventId` in the inbox and ignore duplicates; out-of-order events are handled with `aggregate.version`.
- **Retry:** existing schedule (30 s, 2 min, 10 min, 1 h), then `DEAD`. Honour `Retry-After`. Permanent errors (4xx other than 408/429) go to `DEAD` immediately.
- **Dead letter:** `DEAD` events are visible in an admin list, raise a notification (doc 10 §1) and can be **requeued** by an authorised user after the cause is fixed; requeue is audited.
- **Replay:** an event can be re-sent by `eventId` (same envelope, same id; the consumer inbox makes it safe). A full re-sync is a separate reconciliation job, not a mass replay.
- **Delivery log:** every attempt is stored (`integ.delivery_log`, status code, latency, error, payload hash) and is part of the integration audit trail.
- **Isolation:** payload contains identifiers and business facts only; no database ids of the other system, no shared tables, no shared code. Each side keeps its own links (`product_link`, `location_link`).
- **Security:** service-to-service credentials separate from user tokens; payload signed (HMAC) per partner; replay protection by `eventId` + `occurredAt` window.

## 4. Mobile offline conflict handling **[ADR][DOC][MOB]**

### 4.1 What the shell does today (evidence)

`pms-mobile` queue (`lib/core/offline`): states PENDING, SENDING, DONE, REJECTED; 4xx other than 401/408/429 becomes REJECTED with the server message and a Discard button; network, 408, 429 and 5xx retry with backoff; 401 stops and signs out; nothing is dropped silently; a restart turns SENDING back into PENDING; the queue is stored as an unencrypted JSON file. It has a single command type and no manual-resolution flow.

### 4.2 Operator-facing states

| State | Meaning | What the operator sees |
|---|---|---|
| **Pending sync** | Saved on the device, not yet accepted | Grey clock, "Waiting to send" |
| **Synchronized** | Server accepted (including replay) | Green tick, timestamp; may be hidden after review |
| **Rejected by server** | Server refused for a business reason; will **not** retry | Red, server reason, **Edit and resend**, **Discard** |
| **Needs operator action** | Retries exhausted, or permission/location changed, or command older than 14 days | Orange, reason, **Retry**, **Discard** |

A rejected or failed transaction is never shown as successful and never removed without an explicit operator action (a discard writes a local audit note and, if the command had reached the server, nothing else).

### 4.3 Conflict response format

Business rejections use the error body from §2 with a stable `code`, `retryable: false`, and `details` the app can render. Initial codes the mobile app must handle: `INSUFFICIENT_STOCK`, `ITEM_NOT_AVAILABLE`, `LOT_QUARANTINED`, `LOT_EXPIRED`, `WORK_ORDER_CLOSED`, `OPERATION_ALREADY_COMPLETED`, `DOCUMENT_STATE_CHANGED`, `LOCATION_INACTIVE`, `PERMISSION_REVOKED`, `OUT_OF_SCOPE`, `IDEMPOTENCY_KEY_REUSED`, `UPGRADE_REQUIRED`. `retryable: true` only for infrastructure conditions (5xx, 408, 429, `IDEMPOTENCY_IN_PROGRESS`).

### 4.4 Rules

- **Retry policy:** only retryable errors; backoff 30 s, 2 min, 10 min, 1 h, then wait for the user ("Needs operator action"). Never retry a business rejection automatically.
- **Order:** commands for the same document are sent in creation order; a rejected command **blocks later dependent commands** for that document (they move to "Needs operator action") so the operator never posts step 3 after a rejected step 2.
- **Manual resolution:** *Edit and resend* creates a **new command with a new key** that references the old one (`replacesCommandId`); *Discard* keeps a local history row.
- **Local history:** last 30 days of commands with final state are kept on the device for support, then purged.
- **Server reconciliation:** each device can call `GET /api/v1/commands?deviceId=…&since=…` (planned) to learn the server's view of recent keys, so a device that lost its queue can reconcile. Server side, replays and rejects are counted for monitoring.
- **Audit:** an accepted command writes the normal audit row with `correlation_id` = the command id; a rejection is logged server-side with code and principal.
- **Permissions and scope:** the server re-checks permission and scope at send time. A revoked permission yields `PERMISSION_REVOKED` (not retryable). The app refreshes `/me` after any `403`/`404 out-of-scope` and removes screens the user can no longer use.
- **Minimum version:** `UPGRADE_REQUIRED` (426) is returned when `X-App-Version` is below the minimum for the endpoint; queued commands stay on the device until the app is upgraded (never dropped).
- **Storage:** the local queue must be encrypted before any real data is processed (known gap, doc 11 §4.4).
