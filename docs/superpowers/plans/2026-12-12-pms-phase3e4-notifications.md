# PMS Phase 3e-4 — In-App Notifications (plan)

Design: `docs/superpowers/specs/2026-12-12-pms-phase3e-remaining-design.md`. Branch: `feat/pms-phase3e4-notifications` (stacked on `feat/pms-phase3e3-reorder-expiry-jobs`). Flyway `V17`.

- [ ] Task 1: `V17__notifications.sql` (`notif.notification`, `NOTIF_VIEW` permission) + `NotificationOwnershipTest.java` + `StandaloneArchitectureTest.java` rules for `com.pms.notification`.
- [ ] Task 2: Add `RecipientDirectory` (`com.pms.platform.scope`), `IamRecipientDirectory` (`com.pms.iam`), and event publishing on `WorkOrderService.hold`, `AdjustmentService.submit`, `PurchaseOrderService.submit`, `BomService.submit`, `RoutingService.submit`.
- [ ] Task 3: Write TDD `NotificationApiIT.java` (low stock, expiring/expired lots, WO hold, waiting approvals, factory-scope filtering, grant revocation, unread dedup, doc 08 §2 pagination, cross-user 404).
- [ ] Task 4: Implement `com.pms.notification` (`NotificationDtos`, `NotificationService`, `NotificationEventListener`, `NotificationController`).
- [ ] Task 5: `pms-web` (header bell/badge in `AppLayout.tsx`, `NotificationsPage.tsx` + `NotificationsPage.test.tsx`) and `pms-mobile` (`HomeScreen` bell/badge, `NotificationsScreen` at `/notifications`, `notifications_test.dart`).
- [ ] Task 6: Run backend, web, and mobile suites (including full `*IT` if Docker is available); update architecture docs/READMEs/plans only if all tests run and pass; commit branch.
