package com.sms.storefront;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

import com.redis.testcontainers.RedisContainer;
import com.sms.common.web.BusinessRuleException;
import com.sms.customer.Customer;
import com.sms.customer.CustomerRepository;
import com.sms.finance.CustomerPayment;
import com.sms.finance.CustomerPaymentRepository;
import com.sms.finance.FinanceService;
import com.sms.finance.PaymentMethod;
import com.sms.finance.PaymentType;
import com.sms.finance.dto.RecordPaymentRequest;
import com.sms.foundation.store.Store;
import com.sms.foundation.store.StoreRepository;
import com.sms.pricing.PriceDiscountService;
import com.sms.pricing.dto.DiscountCalculationResult;
import com.sms.inventory.AllocationService;
import com.sms.inventory.ReservationService;
import com.sms.inventory.StockAvailability;
import com.sms.inventory.StockUnit;
import com.sms.inventory.StockUnitRepository;
import com.sms.inventory.StockUnitService;
import com.sms.product.dto.Product;
import com.sms.product.dto.ProductVariant;
import com.sms.product.repository.ProductRepository;
import com.sms.product.repository.ProductVariantRepository;
import com.sms.sales.SalesOrder;
import com.sms.sales.SalesOrderItem;
import com.sms.sales.SalesOrderItemRepository;
import com.sms.sales.SalesOrderRepository;
import com.sms.sales.SalesOrderResponse;
import com.sms.sales.SalesOrderService;
import com.sms.sales.SalesOrderStatus;
import com.sms.storefront.dto.CheckoutRequest;
import com.sms.storefront.dto.CheckoutResponse;
import com.sms.storefront.dto.StagePickupRequest;
import com.sms.storefront.dto.VerifyHandoverRequest;
import com.sms.storefront.model.FulfillmentGroup;
import com.sms.storefront.repository.FulfillmentGroupRepository;
import com.sms.storefront.service.StorefrontCheckoutService;
import com.sms.storefront.service.StorefrontHoldExpiryService;
import com.sms.storefront.service.StorefrontPickupService;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Stock holds against a real PostgreSQL: row locks and schema constraints cannot be proven with mocks. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        "sms.storefront.hold.sweep-ms=86400000",
        "sms.storefront.hold.initial-delay-ms=86400000"
})
class CheckoutHoldIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
            .withStartupTimeoutSeconds(300);

    @Container
    static RedisContainer redis = new RedisContainer(DockerImageName.parse("redis:7-alpine"));

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired StorefrontCheckoutService checkoutService;
    @Autowired SalesOrderRepository salesOrderRepository;
    @Autowired StoreRepository storeRepository;
    @Autowired ProductRepository productRepository;
    @Autowired ProductVariantRepository productVariantRepository;
    @Autowired StockUnitRepository stockUnitRepository;
    @Autowired TransactionTemplate tx;
    @Autowired ReservationService reservationService;
    @Autowired CustomerRepository customerRepository;
    @Autowired SalesOrderItemRepository salesOrderItemRepository;
    @MockitoSpyBean PriceDiscountService discountService;
    @Autowired StorefrontHoldExpiryService expiryService;
    @Autowired SalesOrderService salesOrderService;
    @Autowired AllocationService allocationService;
    @Autowired CustomerPaymentRepository paymentRepository;
    @Autowired FulfillmentGroupRepository fulfillmentGroupRepository;
    @Autowired StockUnitService stockUnitService;
    @Autowired FinanceService financeService;
    @Autowired StorefrontPickupService pickupService;

    @Test
    void onlineCheckoutPersistsOnRealSchema() {
        Store store = store();
        ProductVariant variant = variant();
        stock(store, variant, 1);

        CheckoutResponse response = checkoutService.processCheckout(
                request(store, "QRIS", new CheckoutRequest.CheckoutItemDto(variant.getId(), 1)));

        assertThat(salesOrderRepository.findById(response.orderId())).isPresent();
    }

    @Test
    void staffViewOfAnOnlineOrderHasNoSalesperson() {
        Store store = store();
        ProductVariant variant = variant();
        stock(store, variant, 1);
        CheckoutResponse response = checkoutService.processCheckout(
                request(store, "QRIS", new CheckoutRequest.CheckoutItemDto(variant.getId(), 1)));

        SalesOrderResponse view = tx.execute(status ->
                SalesOrderResponse.from(salesOrderRepository.findById(response.orderId()).orElseThrow()));

        assertThat(view.salespersonEmployeeId()).isNull();
    }

    @Test
    void concurrentClaimsForLastUnitReserveItOnce() throws Exception {
        Store store = store();
        ProductVariant variant = variant();
        stock(store, variant, 1);
        List<SalesOrder> orders = List.of(order(store, variant, 1), order(store, variant, 1));
        CountDownLatch bothClaimed = new CountDownLatch(2);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (SalesOrder order : orders) {
                results.add(pool.submit(() -> tx.execute(status -> {
                    int held = reservationService.reserveForSalesOrder(order).values().stream()
                            .mapToInt(Integer::intValue).sum();
                    bothClaimed.countDown();
                    await(bothClaimed); // neither commits until both have tried to claim
                    return held;
                })));
            }
            int total = 0;
            for (Future<Integer> result : results) {
                total += result.get(30, TimeUnit.SECONDS);
            }
            assertThat(total).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void twoLinesOfSameVariantClaimDistinctUnits() {
        Store store = store();
        ProductVariant variant = variant();
        stock(store, variant, 2);
        SalesOrder order = order(store, variant, 1, 1);

        Map<UUID, Integer> held = reservationService.reserveForSalesOrder(order);

        assertThat(held.values()).containsExactly(1, 1);
        List<StockUnit> reserved = stockUnitRepository.findByReservedForSoItemIdIn(List.copyOf(held.keySet()));
        assertThat(reserved).extracting(unit -> unit.getReservedForSoItem().getId())
                .containsExactlyInAnyOrderElementsOf(held.keySet());
    }

    @Test
    void checkoutReservesUnitsAndSetsExpiry() {
        Store store = store();
        ProductVariant variant = variant();
        stock(store, variant, 2);
        Instant before = Instant.now();

        CheckoutResponse response = checkoutService.processCheckout(
                request(store, "QRIS", line(variant, 1)));

        assertThat(units(store, variant, StockAvailability.RESERVED)).hasSize(1);
        assertThat(units(store, variant, StockAvailability.AVAILABLE)).hasSize(1);
        Instant expiresAt = salesOrderRepository.findById(response.orderId()).orElseThrow().getPaymentExpiresAt();
        assertThat(expiresAt).isCloseTo(before.plus(30, ChronoUnit.MINUTES), within(1, ChronoUnit.MINUTES));
        assertThat(response.paymentInstructions().expiryTime()).isCloseTo(expiresAt, within(1, ChronoUnit.SECONDS));
    }

    @Test
    void shortStockHoldsWhatExistsAndRequiresDeposit() {
        Store store = store();
        ProductVariant variant = variant();
        stock(store, variant, 1);

        CheckoutResponse response = checkoutService.processCheckout(
                request(store, "QRIS", line(variant, 3)));

        assertThat(units(store, variant, StockAvailability.RESERVED)).hasSize(1);
        assertThat(response.requiredDepositAmount()).isEqualByComparingTo(
                response.totalAmount().multiply(new BigDecimal("0.30")).setScale(0, RoundingMode.HALF_UP));
        assertThat(response.fulfillmentGroups()).singleElement()
                .satisfies(group -> assertThat(group.status()).isEqualTo("AWAITING_PROCUREMENT"));
    }

    @Test
    void stockInAnotherStoreIsNotHeld() {
        Store chosen = store();
        Store other = store();
        ProductVariant variant = variant();
        stock(other, variant, 1);

        CheckoutResponse response = checkoutService.processCheckout(
                request(chosen, "QRIS", line(variant, 1)));

        assertThat(units(other, variant, StockAvailability.AVAILABLE)).hasSize(1);
        assertThat(response.fulfillmentGroups().get(0).status()).isEqualTo("AWAITING_PROCUREMENT");
    }

    @Test
    void codWithoutDepositHasNoExpiry() {
        Store store = store();
        ProductVariant variant = variant();
        stock(store, variant, 1);

        CheckoutResponse response = checkoutService.processCheckout(
                request(store, "COD_DRIVER", line(variant, 1)));

        assertThat(salesOrderRepository.findById(response.orderId()).orElseThrow().getPaymentExpiresAt()).isNull();
        assertThat(units(store, variant, StockAvailability.RESERVED)).hasSize(1);
    }

    @Test
    void failedSecondLineReservesNothing() {
        Store store = store();
        ProductVariant first = variant();
        ProductVariant flashSale = variant();
        stock(store, first, 1);
        doAnswer(call -> {
            BigDecimal price = call.getArgument(3);
            return new DiscountCalculationResult(price, price, BigDecimal.ZERO, 0, null, null, null,
                    false, true, null);
        }).when(discountService).calculateDiscount(any(), eq(flashSale.getId()), any(), any(), anyInt());

        // the flash-sale shortfall is only known after the first line has already claimed its unit
        assertThatThrownBy(() -> checkoutService.processCheckout(
                request(store, "QRIS", line(first, 1), line(flashSale, 1))))
                .isInstanceOf(BusinessRuleException.class);

        assertThat(units(store, first, StockAvailability.AVAILABLE)).hasSize(1);
    }

    @Test
    void fourthOpenHoldIsRejected() {
        Store store = store();
        ProductVariant variant = variant();
        CheckoutRequest request = request(store, "QRIS", line(variant, 1));
        for (int i = 0; i < 3; i++) {
            checkoutService.processCheckout(request);
        }

        assertThatThrownBy(() -> checkoutService.processCheckout(request))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void nonPositiveQuantityIsInvalid() {
        Store store = store();
        ProductVariant variant = variant();
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            for (int quantity : new int[] {0, -1}) {
                assertThat(factory.getValidator().validate(request(store, "QRIS", line(variant, quantity))))
                        .as("quantity %s", quantity).hasSize(1);
            }
        }
    }

    @Test
    void expiredUnpaidOrderIsCancelledAndReleased() {
        Held held = heldOrder("QRIS");

        assertThat(expiryService.expireDueHolds(tomorrow())).isPositive();

        SalesOrder order = reload(held);
        assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.CANCELLED);
        assertThat(order.getCancelReason()).isEqualTo("Payment window expired");
        assertThat(order.getPaymentExpiresAt()).isNull();
        assertThat(units(held, StockAvailability.AVAILABLE)).hasSize(1);
        assertThat(groupStatuses(held)).containsOnly("CANCELLED");
        assertThat(expiryService.expireDueHolds(tomorrow())).isZero();
    }

    @Test
    void unexpiredAndPaidOrdersAreUntouched() {
        Held unexpired = heldOrder("QRIS");
        expiryService.expireDueHolds(Instant.now());
        assertThat(reload(unexpired).getStatus()).isEqualTo(SalesOrderStatus.CONFIRMED);

        Held paid = heldOrder("QRIS");
        checkoutService.simulatePayment(paid.orderId());
        expiryService.expireDueHolds(tomorrow());

        assertThat(reload(paid).getStatus()).isEqualTo(SalesOrderStatus.CONFIRMED);
        assertThat(units(paid, StockAvailability.RESERVED)).hasSize(1);
    }

    @Test
    void orderWithFinancePaymentIsNotCancelled() {
        Held held = heldOrder("QRIS");
        recordFinancePayment(held);

        expiryService.expireDueHolds(tomorrow());

        assertKeptForStaff(held);
    }

    @Test
    void orderAlreadyHandedOverIsNotCancelled() {
        Held held = heldOrder("QRIS");
        tx.executeWithoutResult(status -> groups(held).forEach(group -> group.setStatus("COMPLETED")));

        expiryService.expireDueHolds(tomorrow());

        assertKeptForStaff(held);
    }

    @Test
    void orderWithAnAllocatedUnitIsNotCancelled() {
        Held held = heldOrder("QRIS");
        StockUnit unit = units(held, StockAvailability.RESERVED).get(0);
        allocationService.allocate(unit.getReservedForSoItem().getId(), unit.getId());

        expiryService.expireDueHolds(tomorrow());

        assertKeptForStaff(held);
    }

    @Test
    void paymentAfterExpiryIsRejected() {
        Held held = heldOrder("QRIS");
        tx.executeWithoutResult(status -> salesOrderRepository.findById(held.orderId()).orElseThrow()
                .setPaymentExpiresAt(Instant.now().minusSeconds(1)));

        assertThatThrownBy(() -> checkoutService.simulatePayment(held.orderId()))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(reload(held).isDepositPaid()).isFalse();
    }

    @Test
    void paymentForACancelledOrderIsRejected() {
        Held held = heldOrder("QRIS");
        expiryService.expireDueHolds(tomorrow());

        assertThatThrownBy(() -> checkoutService.simulatePayment(held.orderId()))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(reload(held).isDepositPaid()).isFalse();
    }

    @Test
    void paymentInTimeClearsExpiry() {
        Held held = heldOrder("QRIS");

        checkoutService.simulatePayment(held.orderId());

        assertThat(reload(held).isDepositPaid()).isTrue();
        assertThat(reload(held).getPaymentExpiresAt()).isNull();
    }

    @Test
    void staffCanCancelUnpaidOnlineOrder() {
        Held held = heldOrder("COD_DRIVER");

        salesOrderService.cancel(held.orderId(), "Customer unreachable");

        assertThat(reload(held).getStatus()).isEqualTo(SalesOrderStatus.CANCELLED);
        assertThat(units(held, StockAvailability.AVAILABLE)).hasSize(1);
        assertThat(groupStatuses(held)).containsOnly("CANCELLED");
    }

    @Test
    void staffCannotCancelConfirmedOrderThatIsPaidOrNotOnline() {
        Held paid = heldOrder("QRIS");
        checkoutService.simulatePayment(paid.orderId());
        Held employee = heldOrder("COD_DRIVER");
        tx.executeWithoutResult(status -> salesOrderRepository.findById(employee.orderId()).orElseThrow()
                .setOrderSource("EMPLOYEE"));
        Held paidInFinance = heldOrder("QRIS");
        recordFinancePayment(paidInFinance);

        for (Held held : List.of(paid, employee, paidInFinance)) {
            assertThatThrownBy(() -> salesOrderService.cancel(held.orderId(), "no"))
                    .isInstanceOf(BusinessRuleException.class);
            assertThat(units(held, StockAvailability.RESERVED)).hasSize(1);
        }
    }

    @Test
    void unitAllocatedToAnotherOrderIsNotClaimed() {
        Store store = store();
        ProductVariant variant = variant();
        StockUnit unit = stock(store, variant, 1).get(0);
        SalesOrder backorder = order(store, variant, 1);
        UUID itemId = tx.execute(status -> salesOrderItemRepository.findBySalesOrderId(backorder.getId()).get(0).getId());
        allocationService.allocate(itemId, unit.getId());

        checkoutService.processCheckout(request(store, "QRIS", line(variant, 1)));

        assertThat(units(store, variant, StockAvailability.AVAILABLE)).hasSize(1);
    }

    @Test
    void expiryDoesNotPutADamagedUnitBackOnSale() {
        Held held = heldOrder("QRIS");
        StockUnit unit = units(held, StockAvailability.RESERVED).get(0);
        stockUnitService.adjustAvailability(unit.getId(), StockAvailability.UNAVAILABLE, "torn fabric");

        expiryService.expireDueHolds(tomorrow());

        assertThat(units(held, StockAvailability.UNAVAILABLE)).singleElement()
                .satisfies(damaged -> assertThat(damaged.getReservedForSoItem()).isNull());
        assertThat(units(held, StockAvailability.AVAILABLE)).isEmpty();
    }

    @Test
    void financeRejectsPaymentForACancelledOrder() {
        Held held = heldOrder("QRIS");
        expiryService.expireDueHolds(tomorrow());
        RecordPaymentRequest payment = tx.execute(status -> {
            SalesOrder order = reload(held);
            RecordPaymentRequest request = new RecordPaymentRequest();
            request.setStoreId(order.getStore().getId());
            request.setCustomerId(order.getCustomer().getId());
            request.setSalesOrderId(order.getId());
            request.setAmount(BigDecimal.TEN);
            request.setPaymentType(PaymentType.DOWN_PAYMENT);
            request.setPaymentMethod(PaymentMethod.CASH);
            return request;
        });

        assertThatThrownBy(() -> financeService.recordPayment(payment))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("cancelled");
    }

    @Test
    void cancelledPickupCannotBeStagedOrHandedOver() {
        Held held = heldOrder("QRIS");
        FulfillmentGroup group = groups(held).get(0);
        expiryService.expireDueHolds(tomorrow());

        StagePickupRequest stage = new StagePickupRequest();
        stage.setFulfillmentGroupId(group.getId());
        stage.setStagingRackLocation("A-01");
        assertThatThrownBy(() -> pickupService.stagePickupGroup(stage))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> pickupService.verifyHandover(
                VerifyHandoverRequest.builder().pickupPassCode(group.getPickupPassCode()).build()))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(groupStatuses(held)).containsOnly("CANCELLED");
    }

    @Test
    void unknownOrderSourceIsTreatedAsWeb() {
        Store store = store();
        ProductVariant variant = variant();
        CheckoutRequest base = request(store, "COD_DRIVER", line(variant, 1));
        CheckoutRequest odd = new CheckoutRequest(base.customerName(), base.customerEmail(), base.customerPhone(),
                null, "COMPLETE", "PICKUP", store.getId(), "COD_DRIVER", null, "X", base.items());

        CheckoutResponse response = checkoutService.processCheckout(odd);

        assertThat(salesOrderRepository.findById(response.orderId()).orElseThrow().getOrderSource())
                .isEqualTo("ONLINE_WEB");
    }

    @Test
    void deliveryOrderUsesTheFirstActiveStoreByCode() {
        Store closed = new Store();
        closed.setCode("0-" + unique());
        closed.setName("Closed");
        closed.setActive(false);
        storeRepository.save(closed);
        Store main = new Store();
        main.setCode("1-" + unique());
        main.setName("Main");
        storeRepository.save(main);
        ProductVariant variant = variant();
        stock(main, variant, 1);
        CheckoutRequest base = request(main, "QRIS", line(variant, 1));

        checkoutService.processCheckout(new CheckoutRequest(base.customerName(), base.customerEmail(),
                base.customerPhone(), null, "COMPLETE", "DELIVERY", null, "QRIS", null, "ONLINE_WEB", base.items()));

        assertThat(units(main, variant, StockAvailability.RESERVED)).hasSize(1);
    }

    private record Held(UUID orderId, Store store, ProductVariant variant) {}

    /** A fresh web order holding the only unit of a new variant. */
    private Held heldOrder(String paymentMethod) {
        Store store = store();
        ProductVariant variant = variant();
        stock(store, variant, 1);
        CheckoutResponse response = checkoutService.processCheckout(
                request(store, paymentMethod, line(variant, 1)));
        return new Held(response.orderId(), store, variant);
    }

    private static Instant tomorrow() {
        return Instant.now().plus(2, ChronoUnit.DAYS);
    }

    private SalesOrder reload(Held held) {
        return salesOrderRepository.findById(held.orderId()).orElseThrow();
    }

    private List<StockUnit> units(Held held, StockAvailability availability) {
        return units(held.store(), held.variant(), availability);
    }

    private List<FulfillmentGroup> groups(Held held) {
        return fulfillmentGroupRepository.findBySalesOrderIdOrderByGroupNumberAsc(held.orderId());
    }

    private List<String> groupStatuses(Held held) {
        return groups(held).stream().map(FulfillmentGroup::getStatus).toList();
    }

    private void assertKeptForStaff(Held held) {
        assertThat(reload(held).getStatus()).isEqualTo(SalesOrderStatus.CONFIRMED);
        assertThat(reload(held).getPaymentExpiresAt()).isNull();
        assertThat(units(held, StockAvailability.RESERVED)).hasSize(1);
    }

    private void recordFinancePayment(Held held) {
        tx.executeWithoutResult(status -> {
            SalesOrder order = reload(held);
            CustomerPayment payment = new CustomerPayment();
            payment.setPaymentNumber("PAY-" + unique());
            payment.setStore(order.getStore());
            payment.setCustomer(order.getCustomer());
            payment.setSalesOrder(order);
            payment.setAmount(BigDecimal.TEN);
            paymentRepository.save(payment);
        });
    }

    private static CheckoutRequest.CheckoutItemDto line(ProductVariant variant, int quantity) {
        return new CheckoutRequest.CheckoutItemDto(variant.getId(), quantity);
    }

    private List<StockUnit> units(Store store, ProductVariant variant, StockAvailability availability) {
        return stockUnitRepository.search(store.getId(), variant.getId(), availability);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A saved order with one line per quantity, all for the same variant. */
    private SalesOrder order(Store store, ProductVariant variant, int... quantities) {
        Customer customer = new Customer();
        customer.setFullName("Buyer");
        SalesOrder order = new SalesOrder();
        order.setStore(store);
        order.setCustomer(customerRepository.save(customer));
        order.setStatus(SalesOrderStatus.CONFIRMED);
        order.setOrderSource("ONLINE_WEB");
        SalesOrder saved = salesOrderRepository.save(order);
        for (int quantity : quantities) {
            SalesOrderItem item = new SalesOrderItem();
            item.setSalesOrder(saved);
            item.setProductVariant(variant);
            item.setQuantity(quantity);
            item.setReferencePrice(BigDecimal.TEN);
            item.setFinalPrice(BigDecimal.TEN);
            salesOrderItemRepository.save(item);
        }
        return saved;
    }

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private Store store() {
        Store store = new Store();
        store.setCode("T-" + unique());
        store.setName("Test Store");
        return storeRepository.save(store);
    }

    private ProductVariant variant() {
        Product product = new Product();
        product.setCode("P-" + unique());
        product.setName("Sofa");
        product = productRepository.save(product);

        ProductVariant variant = new ProductVariant();
        variant.setProduct(product);
        variant.setSku("SKU-" + unique());
        variant.setVariantName("Grey");
        return productVariantRepository.save(variant);
    }

    private List<StockUnit> stock(Store store, ProductVariant variant, int count) {
        List<StockUnit> units = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            StockUnit unit = new StockUnit();
            unit.setCurrentStore(store);
            unit.setProductVariant(variant);
            units.add(stockUnitRepository.save(unit));
        }
        return units;
    }

    private CheckoutRequest request(Store store, String paymentMethod, CheckoutRequest.CheckoutItemDto... items) {
        String id = unique();
        return new CheckoutRequest("Buyer " + id, id + "@example.test", "08" + id, null,
                "COMPLETE", "PICKUP", store.getId(), paymentMethod, null, "ONLINE_WEB", List.of(items));
    }
}
