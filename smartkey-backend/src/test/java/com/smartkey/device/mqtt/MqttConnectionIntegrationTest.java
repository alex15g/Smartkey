package com.smartkey.device.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

import com.smartkey.device.service.DeviceMessageRouter;

class MqttConnectionIntegrationTest {

    @Test
    void mqttRefusesToStartWithoutCredentialsOutsideDevelopment() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("production");
        MqttConnection connection = new MqttConnection(new MqttProperties(true, "tcp://localhost:1883", "backend",
                null, null, Duration.ofSeconds(1), Duration.ofSeconds(1)),
                org.mockito.Mockito.mock(DeviceMessageRouter.class), environment);

        assertThatThrownBy(connection::start).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("credentials are required");
    }

    @Test
    void transientHandlerFailureLeavesQosOneMessageForRedelivery() throws Exception {
        DeviceMessageRouter router = org.mockito.Mockito.mock(DeviceMessageRouter.class);
        AtomicInteger deliveries = new AtomicInteger();
        CountDownLatch redelivered = new CountDownLatch(1);
        doAnswer(invocation -> {
            if (deliveries.incrementAndGet() == 1) throw new IllegalStateException("temporary persistence failure");
            redelivered.countDown();
            return null;
        }).when(router).route(anyString(), anyString());

        try (GenericContainer<?> broker = new GenericContainer<>("eclipse-mosquitto:2")
                .withExposedPorts(1883)
                .withCopyFileToContainer(MountableFile.forClasspathResource("mosquitto-test.conf"),
                        "/mosquitto/config/mosquitto.conf")
                .withCommand("mosquitto -c /mosquitto/config/mosquitto.conf")
                .waitingFor(Wait.forListeningPort())) {
            broker.start();
            String brokerUrl = "tcp://" + broker.getHost() + ":" + broker.getMappedPort(1883);
            MockEnvironment environment = new MockEnvironment();
            environment.setActiveProfiles("development");
            MqttConnection backend = new MqttConnection(new MqttProperties(true, brokerUrl, "be-" + UUID.randomUUID().toString().substring(0, 8),
                    null, null, Duration.ofMillis(250), Duration.ofSeconds(2)), router, environment);
            MqttClient device = null;
            try {
                backend.start();
                device = new MqttClient(brokerUrl, "dev-" + UUID.randomUUID().toString().substring(0, 8));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (!backend.isSubscribed() && System.nanoTime() < deadline) Thread.sleep(25);
                assertThat(backend.isSubscribed()).isTrue();
                device.connect(new MqttConnectOptions());
                MqttMessage message = new MqttMessage("{\"messageId\":\"event-1\"}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                message.setQos(1);
                device.publish("smartkey/devices/box-1/events", message);

                assertThat(redelivered.await(15, TimeUnit.SECONDS)).isTrue();
                assertThat(deliveries.get()).isGreaterThanOrEqualTo(2);
            } finally {
                try {
                    if (device != null && device.isConnected()) device.disconnect();
                } finally {
                    try {
                        if (device != null) device.close();
                    } finally {
                        backend.stop();
                    }
                }
            }
        }
    }
}
