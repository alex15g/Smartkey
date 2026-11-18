package com.smartkey.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.auth.domain.User;
import com.smartkey.auth.domain.UserRepository;
import com.smartkey.auth.domain.UserRole;
import com.smartkey.auth.service.JwtService;
import com.smartkey.property.domain.Property;
import com.smartkey.property.domain.PropertyRepository;

// base for integration tests, needs a real postgres (exclusion constraint)
// if SMARTKEY_TEST_DB_URL is set it is used, otherwise a container is started
@SpringBootTest
public abstract class PostgresTestBase {

    @Autowired
    private UserRepository users;

    @Autowired
    private PropertyRepository properties;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    protected String createVerifiedOwnerToken() {
        Instant now = Instant.now();
        User user = users.saveAndFlush(new User("owner-" + UUID.randomUUID() + "@example.test",
                passwordEncoder.encode(UUID.randomUUID().toString()), UserRole.OWNER, now, true));
        properties.saveAndFlush(new Property(user, "Test property", now));
        return jwtService.createAccessToken(user);
    }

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
