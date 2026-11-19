package com.smartkey.device.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartkey.device.service.CredentialBrokerException;

class MqttProvisioningConfigTest {

    @Configuration
    @EnableConfigurationProperties(MqttProvisioningProperties.class)
    @Import(MqttProvisioningGuard.class)
    static class GuardConfig {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(GuardConfig.class).withPropertyValues("smartkey.mqtt.enabled=true");

    @Test
    void productionWithMqttButWithoutProvisioningDoesNotStart() {
        runner.withPropertyValues("spring.profiles.active=production")
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .hasMessageContaining("per-device mqtt provisioning"));
    }

    @Test
    void productionWithProvisioningAndDevelopmentWithoutItStart() {
        runner.withPropertyValues("spring.profiles.active=production", "smartkey.mqtt.provisioning.enabled=true")
                .run(context -> assertThat(context).hasNotFailed());
        runner.withPropertyValues("spring.profiles.active=development")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void provisioningNeedsTheAdminAccount() {
        assertThatThrownBy(() -> new DynamicSecurityBroker(mqtt("ssl://broker.example.test:8883"),
                new MqttProvisioningProperties(true, "", null, "p", Duration.ofSeconds(1)), new ObjectMapper()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("admin username and password");
    }

    @Test
    void unreachableBrokerIsReportedAsUnavailableWithoutLeakingTheCause() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        DynamicSecurityBroker broker = new DynamicSecurityBroker(mqtt("tcp://127.0.0.1:" + closedPort),
                new MqttProvisioningProperties(true, "admin", "admin-test-password", "p", Duration.ofSeconds(1)),
                new ObjectMapper());

        assertThatThrownBy(() -> broker.upsertDevice("box-1", "box-test-password"))
                .isInstanceOf(CredentialBrokerException.class).hasMessage("BROKER_UNAVAILABLE");
        assertThatThrownBy(() -> broker.disableDevice("box-1"))
                .isInstanceOf(CredentialBrokerException.class).hasMessage("BROKER_UNAVAILABLE");
    }

    private MqttProperties mqtt(String url) {
        return new MqttProperties(true, url, "backend", null, null, Duration.ofSeconds(1), Duration.ofSeconds(1), null, null);
    }
}
