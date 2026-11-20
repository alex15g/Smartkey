package com.smartkey.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;

class ProductionStartupValidatorTest {

    //test only values, never used outside automated tests
    private static final String KEY_32 = "dGVzdC1vbmx5LWljYWwta2V5LWZvci1zbWFydGtleTE=";
    private static final String KEY_24 = "dGVzdC1vbmx5LWtleS1zaG9ydA==";
    private static final String DB_PASSWORD = "test-only-db-password-1";
    private static final String MQTT_PASSWORD = "test-only-mqtt-password-1";

    private MockEnvironment valid() {
        return new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://postgres:5432/smartkey")
                .withProperty("spring.datasource.username", "smartkey")
                .withProperty("spring.datasource.password", DB_PASSWORD)
                .withProperty("smartkey.media.storage-path", "/app/data/uploads")
                .withProperty("smartkey.security.jwt.secret", KEY_32)
                .withProperty("smartkey.access.pepper", KEY_32)
                .withProperty("smartkey.access.device-key", "")
                .withProperty("smartkey.messaging.encryption-key", KEY_32)
                .withProperty("smartkey.ical.encryption-key", KEY_32)
                .withProperty("smartkey.rate-limit.trusted-proxies", "172.20.0.0/16")
                .withProperty("smartkey.mqtt.enabled", "true")
                .withProperty("smartkey.mqtt.broker-url", "ssl://mosquitto:8883")
                .withProperty("smartkey.mqtt.truststore-path", "/certs/truststore.p12")
                .withProperty("smartkey.mqtt.username", "smartkey-backend")
                .withProperty("smartkey.mqtt.password", MQTT_PASSWORD)
                .withProperty("smartkey.mqtt.provisioning.enabled", "true")
                .withProperty("smartkey.mqtt.provisioning.admin-username", "smartkey-admin")
                .withProperty("smartkey.mqtt.provisioning.admin-password", MQTT_PASSWORD)
                .withProperty("smartkey.messaging.smtp.enabled", "true")
                .withProperty("smartkey.messaging.smtp.host", "smtp.example.test")
                .withProperty("smartkey.messaging.smtp.from", "noreply@example.test")
                .withProperty("smartkey.messaging.public-base-url", "https://smartkey.example.test");
    }

    private List<String> problems(MockEnvironment environment) {
        return ProductionStartupValidator.validate(environment);
    }

    @Test
    void acceptsACompleteConfiguration() {
        assertThat(problems(valid())).isEmpty();
    }

    @Test
    void reportsEverySettingThatIsMissingInOneMessage() {
        List<String> problems = problems(new MockEnvironment());

        assertThat(problems).anyMatch(p -> p.contains("SMARTKEY_DB_URL"))
                .anyMatch(p -> p.contains("SMARTKEY_DB_PASSWORD"))
                .anyMatch(p -> p.contains("SMARTKEY_JWT_SECRET"))
                .anyMatch(p -> p.contains("SMARTKEY_ACCESS_PEPPER"))
                .anyMatch(p -> p.contains("SMARTKEY_MESSAGE_ENCRYPTION_KEY"))
                .anyMatch(p -> p.contains("SMARTKEY_ICAL_ENCRYPTION_KEY"))
                .anyMatch(p -> p.contains("SMARTKEY_TRUSTED_PROXIES"))
                .anyMatch(p -> p.contains("SMARTKEY_MQTT_ENABLED"))
                .anyMatch(p -> p.contains("SMARTKEY_SMTP_ENABLED"))
                .anyMatch(p -> p.contains("SMARTKEY_PUBLIC_BASE_URL"))
                .anyMatch(p -> p.contains("SMARTKEY_MEDIA_STORAGE_PATH"));
    }

    @Test
    void rejectsTheDefaultDatabasePasswordAndPlaceholders() {
        assertThat(problems(valid().withProperty("spring.datasource.password", "smartkey")))
                .containsExactly("SMARTKEY_DB_PASSWORD still has a default or placeholder value");
        assertThat(problems(valid().withProperty("smartkey.mqtt.password", "<set-me>")))
                .containsExactly("SMARTKEY_MQTT_PASSWORD still has a default or placeholder value");
    }

    @Test
    void rejectsKeysThatAreTooShortOrNotBase64() {
        assertThat(problems(valid().withProperty("smartkey.security.jwt.secret", KEY_24)))
                .containsExactly("SMARTKEY_JWT_SECRET must decode to at least 32 bytes");
        assertThat(problems(valid().withProperty("smartkey.messaging.encryption-key", KEY_24)))
                .containsExactly("SMARTKEY_MESSAGE_ENCRYPTION_KEY must decode to exactly 32 bytes");
        assertThat(problems(valid().withProperty("smartkey.ical.encryption-key", "not base64 !")))
                .containsExactly("SMARTKEY_ICAL_ENCRYPTION_KEY must be valid base64");
    }

    @Test
    void refusesTheSharedDeviceKeyWithoutRepeatingIt() {
        List<String> problems = problems(valid().withProperty("smartkey.access.device-key", "prototype-shared-value"));

        assertThat(problems).hasSize(1);
        assertThat(problems.get(0)).contains("SMARTKEY_DEVICE_KEY").doesNotContain("prototype-shared-value");
    }

    @Test
    void requiresTlsAndProvisioningForTheBroker() {
        assertThat(problems(valid().withProperty("smartkey.mqtt.broker-url", "tcp://mosquitto:1883")))
                .containsExactly("SMARTKEY_MQTT_URL must start with ssl://");
        assertThat(problems(valid().withProperty("smartkey.mqtt.provisioning.enabled", "false")))
                .containsExactly("SMARTKEY_MQTT_PROVISIONING_ENABLED must be true");
        assertThat(problems(valid().withProperty("smartkey.mqtt.truststore-path", "")))
                .containsExactly("SMARTKEY_MQTT_TRUSTSTORE_PATH is required");
    }

    @Test
    void requiresAnHttpsPublicAddressThatIsNotLocal() {
        for (String address : List.of("http://smartkey.example.test", "https://localhost:3000", "https://127.0.0.1", "not an address")) {
            assertThat(problems(valid().withProperty("smartkey.messaging.public-base-url", address)))
                    .as(address).hasSize(1);
        }
    }

    @Test
    void refusesDevelopmentAndDemoProfilesAndApiDocs() {
        MockEnvironment environment = valid().withProperty("springdoc.api-docs.enabled", "true");
        environment.setActiveProfiles("production", "development", "demo");

        assertThat(problems(environment)).containsExactly(
                "the development profile must not be active together with production",
                "the demo profile must not be active together with production",
                "SMARTKEY_API_DOCS_ENABLED must be false");
    }

    @Test
    void requiresTheMediaVolumeToBeConfigured() {
        assertThat(problems(valid().withProperty("smartkey.media.storage-path", "./.smartkey-uploads")))
                .containsExactly("SMARTKEY_MEDIA_STORAGE_PATH must point to a persistent volume");
    }

    //the real application-production.yml with the validator, secrets come only from the test
    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(ProductionStartupValidator.class)
                .withPropertyValues("spring.profiles.active=production");
    }

    @Test
    void theApplicationDoesNotStartWithoutProductionSettings() {
        runner().run(context -> {
            assertThat(context).hasFailed();
            Throwable root = org.springframework.core.NestedExceptionUtils.getRootCause(context.getStartupFailure());
            assertThat(root).isInstanceOf(IllegalStateException.class);
            assertThat(root.getMessage()).contains("invalid production configuration")
                    .contains("SMARTKEY_DB_PASSWORD").doesNotContain("test-device-key");
        });
    }

    @Test
    void theApplicationStartsWithACompleteConfigurationAndTheProductionDefaults() {
        runner().withPropertyValues(
                "spring.datasource.url=jdbc:postgresql://postgres:5432/smartkey",
                "spring.datasource.username=smartkey",
                "spring.datasource.password=" + DB_PASSWORD,
                "smartkey.media.storage-path=/app/data/uploads",
                "smartkey.access.device-key=",
                "smartkey.messaging.encryption-key=" + KEY_32,
                "smartkey.rate-limit.trusted-proxies=172.20.0.0/16",
                "smartkey.mqtt.broker-url=ssl://mosquitto:8883",
                "smartkey.mqtt.truststore-path=/certs/truststore.p12",
                "smartkey.mqtt.username=smartkey-backend",
                "smartkey.mqtt.password=" + MQTT_PASSWORD,
                "smartkey.mqtt.provisioning.admin-username=smartkey-admin",
                "smartkey.mqtt.provisioning.admin-password=" + MQTT_PASSWORD,
                "smartkey.messaging.smtp.enabled=true",
                "smartkey.messaging.smtp.host=smtp.example.test",
                "smartkey.messaging.smtp.from=noreply@example.test",
                "smartkey.messaging.public-base-url=https://smartkey.example.test").run(context -> {
            assertThat(context).hasNotFailed();
            var environment = context.getEnvironment();
            assertThat(environment.getProperty("management.server.port")).isEqualTo("8081");
            assertThat(environment.getProperty("management.endpoint.health.probes.enabled")).isEqualTo("true");
            assertThat(environment.getProperty("management.endpoint.health.group.readiness.include"))
                    .isEqualTo("readinessState,db");
            assertThat(environment.getProperty("management.endpoints.web.exposure.include")).isEqualTo("health");
            assertThat(environment.getProperty("management.health.mail.enabled")).isEqualTo("false");
            assertThat(environment.getProperty("logging.structured.format.console")).isEqualTo("ecs");
            assertThat(environment.getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
            assertThat(environment.getProperty("smartkey.mqtt.enabled")).isEqualTo("true");
        });
    }
}
