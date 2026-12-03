package com.smartkey.device.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.env.MockEnvironment;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

import com.smartkey.device.service.DeadLetterStore;
import com.smartkey.device.service.DeviceMessageRouter;

class MqttConnectionIntegrationTest {

    private static final String EVENTS_TOPIC = "smartkey/devices/box-1/events";

    @Test
    void mqttRefusesToStartWithoutCredentialsOutsideDevelopment() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("production");
        MqttConnection connection = new MqttConnection(new MqttProperties(true, "tcp://localhost:1883", "backend",
                null, null, Duration.ofSeconds(1), Duration.ofSeconds(1), null, null),
                org.mockito.Mockito.mock(DeviceMessageRouter.class), org.mockito.Mockito.mock(DeadLetterStore.class),
                environment);

        assertThatThrownBy(connection::start).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("credentials are required");
    }

    @Test
    void transientHandlerFailureLeavesQosOneMessageForRedelivery() throws Exception {
        DeviceMessageRouter router = org.mockito.Mockito.mock(DeviceMessageRouter.class);
        AtomicInteger deliveries = new AtomicInteger();
        CountDownLatch redelivered = new CountDownLatch(1);
        doAnswer(invocation -> {
            if (deliveries.incrementAndGet() == 1) {
                throw new DataAccessResourceFailureException("database temporarily unavailable");
            }
            redelivered.countDown();
            return true;
        }).when(router).route(anyString(), anyString());

        try (GenericContainer<?> broker = startBroker()) {
            String brokerUrl = brokerUrl(broker);
            DeadLetterStore deadLetters = org.mockito.Mockito.mock(DeadLetterStore.class);
            MqttConnection backend = startBackend(brokerUrl, newClientId("be"), router, deadLetters);
            MqttClient device = connectDevice(brokerUrl);
            try {
                publish(device, "{\"messageId\":\"event-1\"}");

                assertThat(redelivered.await(15, TimeUnit.SECONDS)).isTrue();
                assertThat(deliveries.get()).isGreaterThanOrEqualTo(2);
                verify(deadLetters, never()).save(anyString(), anyString(), any(), any());
            } finally {
                close(device, backend);
            }
        }
    }

    @Test
    void permanentFailureIsAcknowledgedAndDoesNotBlockLaterMessages() throws Exception {
        DeviceMessageRouter router = org.mockito.Mockito.mock(DeviceMessageRouter.class);
        AtomicInteger poisonDeliveries = new AtomicInteger();
        List<String> processed = new CopyOnWriteArrayList<>();
        CountDownLatch validProcessed = new CountDownLatch(2);
        doAnswer(invocation -> {
            String payload = invocation.getArgument(1);
            if (payload.contains("poison")) {
                poisonDeliveries.incrementAndGet();
                throw new NullPointerException("event is null");
            }
            processed.add(payload);
            validProcessed.countDown();
            return true;
        }).when(router).route(anyString(), anyString());

        try (GenericContainer<?> broker = startBroker()) {
            String brokerUrl = brokerUrl(broker);
            DeadLetterStore deadLetters = org.mockito.Mockito.mock(DeadLetterStore.class);
            MqttConnection backend = startBackend(brokerUrl, newClientId("be"), router, deadLetters);
            MqttClient device = connectDevice(brokerUrl);
            try {
                publish(device, "{\"messageId\":\"poison\"}");
                publish(device, "{\"messageId\":\"valid-1\"}");
                publish(device, "{\"messageId\":\"valid-2\"}");

                assertThat(validProcessed.await(15, TimeUnit.SECONDS)).isTrue();
                //a reconnect would make the broker send the poison again, give it the time to happen
                Thread.sleep(1500);
                assertThat(poisonDeliveries.get()).isEqualTo(1);
                assertThat(processed).containsExactly("{\"messageId\":\"valid-1\"}", "{\"messageId\":\"valid-2\"}");
                assertThat(backend.isSubscribed()).isTrue();
                verify(deadLetters).save(eq(EVENTS_TOPIC), eq("{\"messageId\":\"poison\"}"),
                        eq(DeadLetterStore.Reason.PROCESSING_FAILED), contains("NullPointerException"));
            } finally {
                close(device, backend);
            }
        }
    }

    @Test
    void unreadableMessageIsKeptAsDeadLetterAndAcknowledged() throws Exception {
        DeviceMessageRouter router = org.mockito.Mockito.mock(DeviceMessageRouter.class);
        AtomicInteger invalidDeliveries = new AtomicInteger();
        CountDownLatch validProcessed = new CountDownLatch(1);
        doAnswer(invocation -> {
            String payload = invocation.getArgument(1);
            if (payload.equals("null")) {
                invalidDeliveries.incrementAndGet();
                return false;
            }
            validProcessed.countDown();
            return true;
        }).when(router).route(anyString(), anyString());

        try (GenericContainer<?> broker = startBroker()) {
            String brokerUrl = brokerUrl(broker);
            DeadLetterStore deadLetters = org.mockito.Mockito.mock(DeadLetterStore.class);
            MqttConnection backend = startBackend(brokerUrl, newClientId("be"), router, deadLetters);
            MqttClient device = connectDevice(brokerUrl);
            try {
                publish(device, "null");
                publish(device, "{\"messageId\":\"valid-1\"}");

                assertThat(validProcessed.await(15, TimeUnit.SECONDS)).isTrue();
                Thread.sleep(1500);
                assertThat(invalidDeliveries.get()).isEqualTo(1);
                verify(deadLetters).save(EVENTS_TOPIC, "null", DeadLetterStore.Reason.INVALID_PAYLOAD, null);
            } finally {
                close(device, backend);
            }
        }
    }

    @Test
    void ownerAlertRunsAfterTheDeadLetterAndItsFailureStillAcknowledges() throws Exception {
        DeviceMessageRouter router = org.mockito.Mockito.mock(DeviceMessageRouter.class);
        AtomicInteger deliveries = new AtomicInteger();
        doAnswer(invocation -> {
            deliveries.incrementAndGet();
            throw new org.springframework.dao.DataIntegrityViolationException("value violates a constraint");
        }).when(router).route(anyString(), anyString());
        DeadLetterStore deadLetters = org.mockito.Mockito.mock(DeadLetterStore.class);
        CountDownLatch alerted = new CountDownLatch(1);
        doAnswer(invocation -> {
            alerted.countDown();
            throw new IllegalStateException("notification table unavailable");
        }).when(deadLetters).alertOwner(anyString());

        try (GenericContainer<?> broker = startBroker()) {
            String brokerUrl = brokerUrl(broker);
            MqttConnection backend = startBackend(brokerUrl, newClientId("be"), router, deadLetters);
            MqttClient device = connectDevice(brokerUrl);
            try {
                publish(device, "{\"messageId\":\"constraint\"}");

                assertThat(alerted.await(15, TimeUnit.SECONDS)).isTrue();
                Thread.sleep(1500);
                //constraint violations are permanent: stored once, acknowledged, never sent again
                assertThat(deliveries.get()).isEqualTo(1);
                org.mockito.InOrder order = org.mockito.Mockito.inOrder(deadLetters);
                order.verify(deadLetters).save(eq(EVENTS_TOPIC), anyString(), eq(DeadLetterStore.Reason.PROCESSING_FAILED),
                        contains("DataIntegrityViolationException"));
                order.verify(deadLetters).alertOwner(EVENTS_TOPIC);
                assertThat(backend.isSubscribed()).isTrue();
            } finally {
                close(device, backend);
            }
        }
    }

    @Test
    void failedDeadLetterWriteLeavesTheMessageUnacknowledged() throws Exception {
        DeviceMessageRouter router = org.mockito.Mockito.mock(DeviceMessageRouter.class);
        AtomicInteger deliveries = new AtomicInteger();
        doAnswer(invocation -> {
            deliveries.incrementAndGet();
            throw new IllegalStateException("unexpected bug");
        }).when(router).route(anyString(), anyString());
        DeadLetterStore deadLetters = org.mockito.Mockito.mock(DeadLetterStore.class);
        CountDownLatch stored = new CountDownLatch(1);
        AtomicInteger saveCalls = new AtomicInteger();
        doAnswer(invocation -> {
            if (saveCalls.incrementAndGet() == 1) {
                throw new DataAccessResourceFailureException("database temporarily unavailable");
            }
            stored.countDown();
            return null;
        }).when(deadLetters).save(anyString(), anyString(), any(), any());

        try (GenericContainer<?> broker = startBroker()) {
            String brokerUrl = brokerUrl(broker);
            MqttConnection backend = startBackend(brokerUrl, newClientId("be"), router, deadLetters);
            MqttClient device = connectDevice(brokerUrl);
            try {
                publish(device, "{\"messageId\":\"poison\"}");

                //the first copy could not be stored, so the broker had to send the message again
                assertThat(stored.await(15, TimeUnit.SECONDS)).isTrue();
                assertThat(deliveries.get()).isEqualTo(2);
                //once stored it is acknowledged and does not come back
                Thread.sleep(1500);
                assertThat(deliveries.get()).isEqualTo(2);
                assertThat(saveCalls.get()).isEqualTo(2);
            } finally {
                close(device, backend);
            }
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void failedScanDoesNotWriteTheCodeToTheLog(CapturedOutput output) throws Exception {
        DeviceMessageRouter router = org.mockito.Mockito.mock(DeviceMessageRouter.class);
        doThrow(new IllegalStateException("scan failed")).when(router).route(anyString(), anyString());
        DeadLetterStore deadLetters = org.mockito.Mockito.mock(DeadLetterStore.class);
        CountDownLatch stored = new CountDownLatch(1);
        doAnswer(invocation -> {
            stored.countDown();
            return null;
        }).when(deadLetters).save(anyString(), anyString(), any(), any());

        try (GenericContainer<?> broker = startBroker()) {
            String brokerUrl = brokerUrl(broker);
            MqttConnection backend = startBackend(brokerUrl, newClientId("be"), router, deadLetters);
            MqttClient device = connectDevice(brokerUrl);
            try {
                MqttMessage scan = new MqttMessage(("{\"messageId\":\"" + UUID.randomUUID()
                        + "\",\"slot\":1,\"code\":\"918273\"}").getBytes(StandardCharsets.UTF_8));
                scan.setQos(1);
                device.publish("smartkey/devices/box-1/scan", scan);

                assertThat(stored.await(15, TimeUnit.SECONDS)).isTrue();
                assertThat(output.getAll()).contains("goes to the dead letters").doesNotContain("918273");
            } finally {
                close(device, backend);
            }
        }
    }

    @Test
    void acknowledgedMessagesAreNotRedeliveredToTheSameSession() throws Exception {
        DeviceMessageRouter firstRouter = org.mockito.Mockito.mock(DeviceMessageRouter.class);
        CountDownLatch firstDone = new CountDownLatch(2);
        doAnswer(invocation -> {
            String payload = invocation.getArgument(1);
            firstDone.countDown();
            if (payload.contains("poison")) {
                throw new IllegalArgumentException("unknown event");
            }
            return true;
        }).when(firstRouter).route(anyString(), anyString());

        DeviceMessageRouter secondRouter = org.mockito.Mockito.mock(DeviceMessageRouter.class);
        List<String> afterRestart = new CopyOnWriteArrayList<>();
        CountDownLatch markerSeen = new CountDownLatch(1);
        doAnswer(invocation -> {
            String payload = invocation.getArgument(1);
            afterRestart.add(payload);
            if (payload.contains("marker")) {
                markerSeen.countDown();
            }
            return true;
        }).when(secondRouter).route(anyString(), anyString());

        try (GenericContainer<?> broker = startBroker()) {
            String brokerUrl = brokerUrl(broker);
            String backendId = newClientId("be");
            MqttClient device = connectDevice(brokerUrl);
            MqttConnection first = startBackend(brokerUrl, backendId, firstRouter);
            MqttConnection second = null;
            try {
                publish(device, "{\"messageId\":\"poison\"}");
                publish(device, "{\"messageId\":\"valid-1\"}");
                assertThat(firstDone.await(15, TimeUnit.SECONDS)).isTrue();
                first.stop();

                //same client id and persistent session: anything left unacked would come back first
                second = startBackend(brokerUrl, backendId, secondRouter);
                publish(device, "{\"messageId\":\"marker\"}");

                assertThat(markerSeen.await(15, TimeUnit.SECONDS)).isTrue();
                assertThat(afterRestart).containsExactly("{\"messageId\":\"marker\"}");
            } finally {
                close(device, second == null ? first : second);
            }
        }
    }

    //etapa 9 pasul 7: a time published while the box is away must never reach it later, a qos 1 command does
    @Test
    void timeIsNotKeptForADisconnectedBoxButACommandIs() throws Exception {
        String commandsTopic = "smartkey/devices/box-1/commands";
        List<String> received = new CopyOnWriteArrayList<>();
        List<Integer> qos = new CopyOnWriteArrayList<>();
        CountDownLatch liveTime = new CountDownLatch(1);
        CountDownLatch queuedCommand = new CountDownLatch(1);
        MqttCallback callback = new MqttCallback() {
            @Override
            public void connectionLost(Throwable cause) {
            }

            @Override
            public void messageArrived(String topic, MqttMessage message) {
                String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
                received.add(payload);
                qos.add(message.getQos());
                if (payload.contains("live")) {
                    liveTime.countDown();
                }
                if (payload.contains("queued")) {
                    queuedCommand.countDown();
                }
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {
            }
        };
        try (GenericContainer<?> broker = startBroker()) {
            String brokerUrl = brokerUrl(broker);
            String boxId = newClientId("box");
            MqttConnection backend = startBackend(brokerUrl, newClientId("be"),
                    org.mockito.Mockito.mock(DeviceMessageRouter.class));
            MqttClient box = connectPersistentBox(brokerUrl, boxId, callback);
            try {
                box.subscribe(commandsTopic, 1);
                backend.publishAtMostOnce(commandsTopic, "{\"type\":\"TIME\",\"note\":\"live\"}");
                assertThat(liveTime.await(15, TimeUnit.SECONDS)).isTrue();
                assertThat(qos).containsExactly(0);

                box.disconnect();
                box.close();
                backend.publishAtMostOnce(commandsTopic, "{\"type\":\"TIME\",\"note\":\"stale\"}");
                backend.publish(commandsTopic, "{\"type\":\"DENY\",\"note\":\"queued\"}");

                box = connectPersistentBox(brokerUrl, boxId, callback);
                assertThat(queuedCommand.await(15, TimeUnit.SECONDS)).isTrue();
                assertThat(received).noneMatch(payload -> payload.contains("stale"));
            } finally {
                close(box, backend);
            }
        }
    }

    private MqttClient connectPersistentBox(String brokerUrl, String clientId, MqttCallback callback)
            throws MqttException {
        MqttClient box = new MqttClient(brokerUrl, clientId, new MemoryPersistence());
        box.setCallback(callback);
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(false);
        box.connect(options);
        return box;
    }

    private GenericContainer<?> startBroker() {
        GenericContainer<?> broker = new GenericContainer<>("eclipse-mosquitto:2")
                .withExposedPorts(1883)
                .withCopyFileToContainer(MountableFile.forClasspathResource("mosquitto-test.conf"),
                        "/mosquitto/config/mosquitto.conf")
                .withCommand("mosquitto -c /mosquitto/config/mosquitto.conf")
                .waitingFor(Wait.forListeningPort());
        broker.start();
        return broker;
    }

    private String brokerUrl(GenericContainer<?> broker) {
        return "tcp://" + broker.getHost() + ":" + broker.getMappedPort(1883);
    }

    private String newClientId(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private MqttConnection startBackend(String brokerUrl, String clientId, DeviceMessageRouter router)
            throws Exception {
        return startBackend(brokerUrl, clientId, router, org.mockito.Mockito.mock(DeadLetterStore.class));
    }

    private MqttConnection startBackend(String brokerUrl, String clientId, DeviceMessageRouter router,
                                        DeadLetterStore deadLetters) throws Exception {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("development");
        MqttConnection backend = new MqttConnection(new MqttProperties(true, brokerUrl, clientId,
                null, null, Duration.ofMillis(250), Duration.ofSeconds(2), null, null), router, deadLetters, environment);
        backend.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!backend.isSubscribed() && System.nanoTime() < deadline) Thread.sleep(25);
        assertThat(backend.isSubscribed()).isTrue();
        return backend;
    }

    private MqttClient connectDevice(String brokerUrl) throws MqttException {
        MqttClient device = new MqttClient(brokerUrl, newClientId("dev"), new MemoryPersistence());
        device.connect(new MqttConnectOptions());
        return device;
    }

    private void publish(MqttClient device, String payload) throws MqttException {
        MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
        message.setQos(1);
        device.publish(EVENTS_TOPIC, message);
    }

    private void close(MqttClient device, MqttConnection backend) throws MqttException {
        try {
            if (device.isConnected()) device.disconnect();
        } finally {
            try {
                device.close();
            } finally {
                backend.stop();
            }
        }
    }
}
