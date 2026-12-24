package com.sms;

import static org.assertj.core.api.Assertions.assertThat;

import com.redis.testcontainers.RedisContainer;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.EntityType;
import java.util.ArrayList;
import java.util.List;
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

/**
 * The schema Flyway builds must match what the entities map. Booting with ddl-auto=validate checks tables, columns and
 * types; querying each entity proves Hibernate can actually read it. Deliberately fails, not skips, without Docker: a
 * skipped run is how the schema drifted unnoticed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@Testcontainers
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=validate")
class SchemaMappingIntegrationTest {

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

    @Autowired EntityManager entityManager;
    @Autowired TransactionTemplate tx;

    @Test
    void everyEntityCanBeQueried() {
        List<String> failures = new ArrayList<>();

        for (EntityType<?> entity : entityManager.getMetamodel().getEntities()) {
            // one transaction each: PostgreSQL aborts the transaction on the first failed statement
            try {
                tx.executeWithoutResult(status -> entityManager
                        .createQuery("select e from " + entity.getName() + " e", entity.getJavaType())
                        .setMaxResults(1)
                        .getResultList());
            } catch (RuntimeException e) {
                Throwable root = e;
                while (root.getCause() != null) {
                    root = root.getCause();
                }
                failures.add(entity.getName() + ": " + root.getMessage().lines().findFirst().orElse(""));
            }
        }

        assertThat(failures).isEmpty();
    }
}
