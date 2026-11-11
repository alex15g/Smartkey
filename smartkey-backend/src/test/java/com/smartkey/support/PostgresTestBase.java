package com.smartkey.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

// base for integration tests, needs a real postgres (exclusion constraint)
// if SMARTKEY_TEST_DB_URL is set it is used, otherwise a container is started
@SpringBootTest
public abstract class PostgresTestBase {

    private static final String DB_URL_ENV = "SMARTKEY_TEST_DB_URL";
    private static PostgreSQLContainer<?> container;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        String externalUrl = System.getenv(DB_URL_ENV);
        if (externalUrl != null && !externalUrl.isBlank()) {
            registry.add("spring.datasource.url", () -> externalUrl);
            registry.add("spring.datasource.username", () -> envOr("SMARTKEY_TEST_DB_USER", "smartkey"));
            registry.add("spring.datasource.password", () -> envOr("SMARTKEY_TEST_DB_PASSWORD", "smartkey"));
            return;
        }
        startContainer();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }

    private static synchronized void startContainer() {
        if (container == null) {
            container = new PostgreSQLContainer<>("postgres:16-alpine");
            container.start();
        }
    }

    private static String envOr(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
