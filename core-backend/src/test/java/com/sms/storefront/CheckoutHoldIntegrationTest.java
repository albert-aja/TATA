package com.sms.storefront;

import static org.assertj.core.api.Assertions.assertThat;

import com.redis.testcontainers.RedisContainer;
import com.sms.foundation.store.Store;
import com.sms.foundation.store.StoreRepository;
import com.sms.inventory.StockUnit;
import com.sms.inventory.StockUnitRepository;
import com.sms.product.dto.Product;
import com.sms.product.dto.ProductVariant;
import com.sms.product.repository.ProductRepository;
import com.sms.product.repository.ProductVariantRepository;
import com.sms.sales.SalesOrderRepository;
import com.sms.sales.SalesOrderResponse;
import com.sms.storefront.dto.CheckoutRequest;
import com.sms.storefront.dto.CheckoutResponse;
import com.sms.storefront.service.StorefrontCheckoutService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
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
