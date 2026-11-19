package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;

import com.smartkey.SmartkeyApplication;
import com.smartkey.device.service.DeviceProperties;

//starts the real application, not only the properties binder: a bad retry policy must stop the whole startup
class DevicePropertiesStartupTest {

    private static PostgreSQLContainer<?> postgres;

    @BeforeAll
    static void startDatabase() {
        postgres = new PostgreSQLContainer<>("postgres:16-alpine");
        postgres.start();
    }

    @AfterAll
    static void stopDatabase() {
        postgres.stop();
    }

    @Test
    void applicationStartsWithTheDefaultRetryPolicy() {
        try (ConfigurableApplicationContext context = application().run()) {
            assertThat(context.getBean(DeviceProperties.class).maxAttempts()).isEqualTo(5);
        }
    }

    @Test
    void applicationDoesNotStartWhenTheRetriesOutliveTheUnlockTtl() {
        assertThatThrownBy(() -> application()
                .properties("smartkey.device.ack-timeout=29s", "smartkey.device.max-attempts=3").run())
                .rootCause()
                .hasMessageContaining("smartkey.device.max-attempts x (ack-timeout")
                .hasMessageContaining("unlock-ttl = 90s");
    }

    @Test
    void applicationDoesNotStartWithAZeroAckTimeout() {
        assertThatThrownBy(() -> application().properties("smartkey.device.ack-timeout=0s").run())
                .rootCause()
                .hasMessageContaining("smartkey.device.ack-timeout must be a positive duration");
    }

    private SpringApplicationBuilder application() {
        return new SpringApplicationBuilder(SmartkeyApplication.class)
                .web(WebApplicationType.SERVLET)
                .properties("server.port=0", "spring.datasource.url=" + postgres.getJdbcUrl(),
                        "spring.datasource.username=" + postgres.getUsername(),
                        "spring.datasource.password=" + postgres.getPassword());
    }
}
