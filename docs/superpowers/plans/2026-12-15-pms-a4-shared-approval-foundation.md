# PMS A4 — Shared Approval Foundation Implementation Plan & Record

> Status: **Implemented on `main`** (2026-12-15) · Spec: [09-approval-foundation.md](../../architecture/09-approval-foundation.md)

## Scope Delivered
1. **Flyway Migration (`PMS/pms-backend/src/main/resources/db/migration/V29__approval_foundation.sql`):**
   - Created `approval` schema tables: `policy`, `policy_step`, `policy_step_approver`, `request` (with partial unique index preventing duplicate `PENDING` requests per `(doc_type, doc_id)`), `request_step`, `decision`, and `history` (protected by append-only trigger `trg_approval_history_immutable`).
   - Added permissions `APPROVAL_VIEW` and `APPROVAL_POLICY_MANAGE` (`SUPER_ADMIN`).
   - Seeded default active v1 `ORG`-scoped policies for `ADJUSTMENT`, `PURCHASE_ORDER`, `BOM_VERSION`, `ROUTING_VERSION`, and `STOCK_COUNT` so all migrated workflows operate with zero manual setup.
2. **Standalone `com.pms.approval` Module:**
   - Public boundary: `ApprovalService`, `ApprovalOutcomeHandler`, `ApprovalSubmitCommand`, and `ApprovalDtos`.
   - Engine & store: `ApprovalConditionEvaluator`, `ApprovalStore` / `JdbcApprovalStore`, `ApprovalServiceImpl` (multi-step sequential & `PARALLEL_ALL`/`PARALLEL_ANY`, conditional step skipping against submission `metrics`, four-eyes requester != approver, `allow_same_approver` enforcement, policy version snapshot freezing, resubmission superseding prior requests, mandatory `Idempotency-Key` on `/api/v1/approvals/{id}/approve|reject`, and synchronous transactional callbacks via `ObjectProvider<ApprovalOutcomeHandler>`).
   - Policy governance: `ApprovalPolicyService` + `ApprovalPolicyController` (`/api/v1/approval-policies`) and `ApprovalController` (`/api/v1/approvals/inbox`, `/api/v1/approvals`, `/api/v1/approvals/{id}`, `approve`, `reject`, `cancel`).
3. **Architecture & Ownership Enforcement:**
   - `StandaloneArchitectureTest`: `approvalUsesOnlyPlatform` and `otherModulesUseOnlyApprovalPublicApi`.
   - `ApprovalOwnershipTest`: verifies no code outside `com.pms.approval` reads or writes `approval.*` tables.
4. **Migrated PMS Modules Behind Thin Facades:**
   - `AdjustmentService` + `AdjustmentApprovalHandler` (`ADJUSTMENT`)
   - `PurchaseOrderService` + `PurchaseOrderApprovalHandler` (`PURCHASE_ORDER`)
   - `BomService` + `BomApprovalHandler` (`BOM_VERSION`)
   - `RoutingService` + `RoutingApprovalHandler` (`ROUTING_VERSION`)
   - `StockCountService` + `StockCountApprovalHandler` (`STOCK_COUNT`)
5. **Web & Mobile Approval Inbox UIs:**
   - `PMS/pms-web`: `/approvals` (`ApprovalsPage.tsx` with Inbox, All requests, and org-wide `APPROVAL_POLICY_MANAGE`-gated Policies tabs, wired in `navigation.ts` and `App.tsx`, tested by `ApprovalsPage.test.tsx`).
   - `PMS/pms-mobile`: `/approvals` (`ApprovalsScreen` with `Card -> Padding -> Column -> Row` actions, `_DecisionDialog`, `CommandQueue` offline handlers `approval.approve`/`approval.reject`, `QueueScreen` labels, `HomeScreen` entry, tested by `approvals_test.dart`).
