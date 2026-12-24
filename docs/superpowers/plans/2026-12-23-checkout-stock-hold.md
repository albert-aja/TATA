# Checkout Stock Hold Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Online checkout reserves real stock units, and unpaid reservations expire and are released.

**Architecture:** The hold is the existing `stock_unit` reservation, claimed with `FOR UPDATE SKIP LOCKED` inside the checkout transaction. The expiry time lives on `sales_order`; a scheduled job cancels expired unpaid orders and releases their units. No Saga, no Redis lock.

**Tech Stack:** Java 21, Spring Boot 4.1.1, JPA/Hibernate, PostgreSQL 16, Flyway, JUnit 5, Mockito, Testcontainers.

**Spec:** No separate document. The design below was agreed in chat: hold on all SKUs, one database transaction, expiry job, no Saga.

## Global Constraints

- Work in `core-backend/`. Base package `com.sms`.
- The working tree already holds uncommitted work, including `StorefrontCheckoutService`, `StorefrontOrderController`, `SalesOrderRepository`, `application.yml` and migration `V47`. The owner commits it before Task 1. Never `git add -A`; add only the files a task names.
- New migration is `V48__checkout_stock_hold.sql`.
- Holds apply to every SKU, not only low stock.
- Hold windows: QRIS 30 minutes, BANK_TRANSFER_VA 180 minutes, any other method 1440 minutes. No expiry when the required deposit is zero.
- At most 3 unexpired unpaid holds per customer.
- Integration tests need Docker. They use `disabledWithoutDocker`, so a pass only counts when the output says `Skipped: 0`.
- Test command, run in `core-backend/`: `.\mvnw.cmd "-Dtest=<ClassName>" test`

## Review Focus

1. The same variant on two cart lines: each unit is claimed once (Task 2).
2. Staff records a payment in Finance for a web order, then the window passes: the order is not cancelled (Task 4).
3. Payment arrives after the window but before the job runs: rejected (Task 4).
4. Checkout fails on the second line: no unit stays reserved (Task 3).
5. Quantity zero or negative: HTTP 400, nothing saved (Task 3).

## Behavior changes and limits

- **Stock is now per store.** Today checkout counts stock across all stores. After this, only the resolved store's units count, so a delivery order can become a backorder while another store has stock.
- A buyer racing another for the last unit is offered a backorder even if the first checkout later fails.
- A late payment is rejected and the buyer orders again. Refund or re-reserve waits for a real payment gateway, which does not exist yet.
- Cash on delivery orders with no deposit hold stock until staff cancel them. The 3-hold limit does not cover them, and a guest can dodge the limit with a new email and phone. Per-IP rate limiting is not in this plan.

---

### Task 1: Migration and a real-database checkout test

Static reading shows `sales_order.salesperson_employee_id` is `NOT NULL` (V8) and checkout never sets it, and no later migration relaxes it. If so, web checkout fails on a real database; current tests use mocks. This task proves it and fixes it.

**Files:**
- Create: `src/main/resources/db/migration/V48__checkout_stock_hold.sql`
- Create: `src/test/java/com/sms/storefront/CheckoutHoldIntegrationTest.java`
- Modify: `src/main/java/com/sms/sales/SalesOrder.java`, `src/main/java/com/sms/sales/SalesOrderResponse.java`

**Interfaces:**
- Produces: `SalesOrder.getPaymentExpiresAt()/setPaymentExpiresAt(Instant)`; test class with helpers `Store store()`, `ProductVariant variant()`, `List<StockUnit> stock(Store, ProductVariant, int)`, `CheckoutRequest request(Store, String paymentMethod, CheckoutRequest.CheckoutItemDto...)`. Each call creates new rows with unique codes and emails.

- [ ] **Step 1: Write the failing test**

Container setup: copy `InfrastructureIntegrationTest` (annotations, both containers, `@DynamicPropertySource`). Add `@TestPropertySource(properties = {"sms.storefront.hold.sweep-ms=86400000", "sms.storefront.hold.initial-delay-ms=86400000"})`.

```java
@Test
void onlineCheckoutPersistsOnRealSchema() {
    Store store = store();
    ProductVariant variant = variant();
    stock(store, variant, 1);

    CheckoutResponse response = checkoutService.processCheckout(
            request(store, "QRIS", new CheckoutRequest.CheckoutItemDto(variant.getId(), 1)));

    assertThat(salesOrderRepository.findById(response.orderId())).isPresent();
}
```

- [ ] **Step 2: Run it**

Run: `.\mvnw.cmd "-Dtest=CheckoutHoldIntegrationTest" test`
Expected: FAIL with a not-null violation on `salesperson_employee_id`. If it fails for another reason, fix that first and report it. If it passes, report that and keep the test.

- [ ] **Step 3: Write the migration and entity changes**

```sql
alter table sales_order alter column salesperson_employee_id drop not null;
alter table sales_order add column payment_expires_at timestamptz;
create index idx_sales_order_payment_expiry on sales_order (payment_expires_at)
    where payment_expires_at is not null;
```

Add `Instant paymentExpiresAt` (`payment_expires_at`) to `SalesOrder`. In `SalesOrderResponse.from`, return null salesperson fields when `getSalesperson()` is null. `ReportingService` already skips null salespeople, and `workerapp-mobile/lib/features/sales/screens/sales_work_center_screen.dart` reads both fields null-safely.

- [ ] **Step 4: Run the test**

Expected: PASS, `Skipped: 0`.

- [ ] **Step 5: Commit** the four files: `fix(storefront): allow online orders without salesperson, add payment expiry column`

---

### Task 2: Locked unit claim

**Files:**
- Modify: `src/main/java/com/sms/inventory/StockUnitRepository.java`, `ReservationService.java`
- Test: `src/test/java/com/sms/inventory/ReservationServiceTest.java`, `CheckoutHoldIntegrationTest.java`

**Interfaces:**
- Produces: `List<StockUnit> StockUnitRepository.claimAvailable(UUID storeId, UUID variantId, int limit)`
- Produces: `Map<UUID, Integer> ReservationService.reserveForSalesOrder(SalesOrder)`: item id to total units now reserved for it (0 when none). Existing callers ignore the result.

- [ ] **Step 1: Write the failing tests**

In `ReservationServiceTest`, stub `claimAvailable(null, null, 3)` in place of the finder and add `assertThat(result).containsEntry(item.getId(), 2)`.

In the integration test:

```java
@Test
void concurrentClaimsForLastUnitReserveItOnce() // two threads, CountDownLatch, each in its own
// TransactionTemplate: create order + 1 item, call reserveForSalesOrder, await the other thread
// (5s timeout) before committing.
// assert: returned counts sum to 1; exactly 1 unit is RESERVED

@Test
void twoLinesOfSameVariantClaimDistinctUnits() // 2 units, one order with two items of qty 1
// assert: both items map to 1; the two units have different reservedForSoItem
```

- [ ] **Step 2: Run both classes.** Expected: compile failure, `claimAvailable` not found.

- [ ] **Step 3: Implement**

```java
@Query(value = """
        select * from stock_unit
        where current_store_id = :storeId and product_variant_id = :variantId
          and availability_status = 'AVAILABLE'
        order by created_at
        limit :limit
        for update skip locked
        """, nativeQuery = true)
List<StockUnit> claimAvailable(@Param("storeId") UUID storeId, @Param("variantId") UUID variantId,
                               @Param("limit") int limit);
```

`reserveForSalesOrder` claims `remaining` units through it. Staff and checkout paths both go through this method.

- [ ] **Step 4: Run** `.\mvnw.cmd "-Dtest=ReservationServiceTest,CheckoutHoldIntegrationTest" test`. Expected: PASS, `Skipped: 0`.

- [ ] **Step 5: Commit:** `feat(inventory): claim stock units under row lock`

---

### Task 3: Checkout reserves and stamps the expiry

**Files:**
- Create: `src/main/java/com/sms/storefront/service/StorefrontHoldPolicy.java`
- Modify: `StorefrontCheckoutService.java`, `storefront/dto/CheckoutRequest.java`, `sales/SalesOrderRepository.java`
- Test: `CheckoutHoldIntegrationTest.java`, `src/test/java/com/sms/storefront/StorefrontServiceTest.java`

**Interfaces:**
- Consumes: `reserveForSalesOrder` map, `setPaymentExpiresAt`.
- Produces: `@Component StorefrontHoldPolicy` with `Instant expiresAt(String method, BigDecimal requiredDeposit, Instant now)` (null means no expiry) and `int maxOpenHolds()`. Properties: `sms.storefront.hold.qris-minutes:30`, `va-minutes:180`, `default-minutes:1440`, `max-open:3`.
- Produces: `long SalesOrderRepository.countOpenHolds(UUID customerId, Instant now)`: status CONFIRMED, `depositPaid = false`, `paymentExpiresAt > now`.

- [ ] **Step 1: Write the failing tests**

```java
@Test void checkoutReservesUnitsAndSetsExpiry()
// 2 units, qty 1, QRIS -> 1 unit RESERVED for the order's item;
// paymentExpiresAt within 1 min of now+30m; response paymentInstructions expiresAt equals it
@Test void shortStockHoldsWhatExistsAndRequiresDeposit()
// 1 unit, qty 3 -> 1 RESERVED; requiredDepositAmount = 30% of total; group AWAITING_PROCUREMENT
@Test void stockInAnotherStoreIsNotHeld()      // 0 RESERVED, backorder
@Test void codWithoutDepositHasNoExpiry()      // paymentExpiresAt is null
@Test void failedSecondLineReservesNothing()
// line 1 in stock, line 2 an unknown variant id -> throws NotFoundException; 0 units RESERVED
@Test void fourthOpenHoldIsRejected()          // same email 4 times -> 4th throws BusinessRuleException
@Test void nonPositiveQuantityIsInvalid()
// jakarta Validator on a request with quantity 0, then -1 -> one violation each
```

- [ ] **Step 2: Run.** Expected: these FAIL.

- [ ] **Step 3: Implement**

In `processCheckout`: after resolving customer and store, reject when `countOpenHolds >= maxOpenHolds()`. Remove the `stock` count. Save the order and items first, then call `reserveForSalesOrder(order)`; a line requires procurement when its held count is below its quantity. Throw the existing flash-sale error at that point for a short flash-sale line. Then compute the deposit, set it and `paymentExpiresAt` on the order, and build the fulfillment groups. Match lines to items by position, not by `findSoItem` variant lookup, so repeated variants stay separate. `generatePaymentInstructions` takes the expiry and uses it, keeping 48 hours when it is null.

In `CheckoutRequest`: `@Min(1) int quantity` and `@NotEmpty List<@Valid CheckoutItemDto> items`.

In `StorefrontServiceTest`: pass mocked `ReservationService` and `StorefrontHoldPolicy` to the constructor and replace the `countBy...` stubs with a `reserveForSalesOrder` answer.

- [ ] **Step 4: Run** `.\mvnw.cmd "-Dtest=CheckoutHoldIntegrationTest,StorefrontServiceTest" test`. Expected: PASS, `Skipped: 0`.

- [ ] **Step 5: Commit:** `feat(storefront): reserve stock at checkout with payment window`

---

### Task 4: Expiry, payment and staff cancel

**Files:**
- Create: `src/main/java/com/sms/storefront/service/StorefrontHoldExpiryService.java`
- Modify: `SalesOrderRepository.java`, `StorefrontCheckoutService.java` (`simulatePayment`), `sales/SalesOrderService.java` (`cancel`), `src/main/resources/application.yml`
- Test: `CheckoutHoldIntegrationTest.java`, `src/test/java/com/sms/sales/SalesOrderServiceTest.java`

**Interfaces:**
- Produces: `int StorefrontHoldExpiryService.expireDueHolds(Instant now)` (number cancelled) and a `@Scheduled` `sweep()` using `sms.storefront.hold.sweep-ms:60000` and `initial-delay-ms:60000`.
- Produces: `Optional<SalesOrder> SalesOrderRepository.findByIdForUpdate(UUID id)` (`@Lock(PESSIMISTIC_WRITE)`), `List<UUID> findExpiredHoldIds(Instant now)`.

- [ ] **Step 1: Write the failing tests** (pass a future `now` instead of sleeping)

```java
@Test void expiredUnpaidOrderIsCancelledAndReleased()
// returns 1; order CANCELLED, cancelReason "Payment window expired"; units AVAILABLE;
// fulfillment groups "CANCELLED"; a second run returns 0
@Test void unexpiredAndPaidOrdersAreUntouched()
@Test void orderAlreadyHandedOverIsNotCancelled()   // a group is COMPLETED -> returns 0
@Test void orderWithFinancePaymentIsNotCancelled()
// recorded CustomerPayment -> returns 0, units stay RESERVED, paymentExpiresAt cleared
@Test void paymentAfterExpiryIsRejected()
// set paymentExpiresAt to the past, do not sweep -> simulatePayment throws
// BusinessRuleException; depositPaid stays false
@Test void paymentInTimeClearsExpiry()
@Test void staffCanCancelUnpaidOnlineOrder()  // CONFIRMED COD web order -> CANCELLED, units AVAILABLE
```

In `SalesOrderServiceTest`: a CONFIRMED order with source `EMPLOYEE` still cannot be cancelled; a CONFIRMED online order with `depositPaid = true` cannot either.

- [ ] **Step 2: Run.** Expected: FAIL.

- [ ] **Step 3: Implement**

- `expireDueHolds`: one transaction per order (`TransactionTemplate`). Lock with `findByIdForUpdate`, then re-check status, `depositPaid` and expiry. If the order has a `CustomerPayment`, a delivery order, an active unit allocation, or a `COMPLETED` fulfillment group (pickup handover does not check payment), clear `paymentExpiresAt`, log a warning and keep the hold. Otherwise cancel, release through `releaseForSalesOrder`, and set the fulfillment groups to `CANCELLED`. One order's failure must not stop the rest.
- `simulatePayment`: load with `findByIdForUpdate`; reject a CANCELLED order or a past `paymentExpiresAt`; on success set it to null.
- `cancel`: also allow CONFIRMED when the source starts with `ONLINE`, the deposit is unpaid, and there is no payment or delivery order; cancel its fulfillment groups. `SalesOrderService` gains `CustomerPaymentRepository`, `DeliveryOrderRepository` and `FulfillmentGroupRepository`; add the matching mocks in `SalesOrderServiceTest`.
- `application.yml`: add the `sms.storefront.hold` block with the defaults above.

- [ ] **Step 4: Run** `.\mvnw.cmd test`. Expected: PASS, `Skipped: 0` for `CheckoutHoldIntegrationTest`. Report any failure that also occurs without this branch.

- [ ] **Step 5: Commit:** `feat(storefront): expire unpaid holds`
