package com.smartkey.device.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLException;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.MqttSecurityException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import com.smartkey.device.service.DeadLetterStore;
import com.smartkey.device.service.DeviceMessageRouter;
import com.smartkey.simulator.PahoTransport;
import com.smartkey.simulator.SimulatorConfig;
import com.smartkey.support.DynsecTestBroker;
import com.smartkey.support.TestCertificates;

//runs the repository production broker (tls listener, no anonymous, dynamic security accounts) with throwaway certificates
//the certificates are made by the jdk keytool at test time, nothing secret is stored in the repository
class MqttTlsBrokerIntegrationTest {

    private static final String STORE_PASSWORD = TestCertificates.STORE_PASSWORD;
    private static final String BACKEND_PASSWORD = DynsecTestBroker.BACKEND_PASSWORD;
    private static final String BOX_ONE_PASSWORD = "box-one-test-password";
    private static final String BOX_TWO_PASSWORD = "box-two-test-password";

    private static DynsecTestBroker dynsec;
    private static String tlsUrl;
    private static Path trustStore;
    private static Path foreignTrustStore;
    private static DynamicSecurityBroker accounts;

    //box accounts are created through the same provisioning client the backend uses
    @BeforeAll
    static void startBroker() throws Exception {
        dynsec = DynsecTestBroker.start();
        tlsUrl = dynsec.tlsUrl();
        trustStore = dynsec.trustStore();
        foreignTrustStore = dynsec.foreignTrustStore();
        accounts = new DynamicSecurityBroker(new MqttProperties(true, tlsUrl, "unused", null, null, Duration.ofSeconds(1),
                Duration.ofSeconds(5), trustStore.toString(), STORE_PASSWORD),
                new MqttProvisioningProperties(true, DynsecTestBroker.ADMIN_USER, DynsecTestBroker.ADMIN_PASSWORD,
                        "provisioning-" + UUID.randomUUID().toString().substring(0, 8), Duration.ofSeconds(5)),
                new com.fasterxml.jackson.databind.ObjectMapper());
        accounts.upsertDevice("box-1", BOX_ONE_PASSWORD);
        accounts.upsertDevice("box-2", BOX_TWO_PASSWORD);
    }

    @AfterAll
    static void closeAccounts() {
        if (accounts != null) accounts.close();
    }

    @Test
    void backendConnectsOverTlsInProductionAndReceivesTheEventsOfABox() throws Exception {
        Received received = new Received(1);
        MqttConnection backend = productionBackend(received.router());
        MqttClient box = device("box-1", BOX_ONE_PASSWORD);
        try {
            publish(box, "smartkey/devices/box-1/events", "{\"messageId\":\"own\"}");

            assertThat(received.await()).isTrue();
            assertThat(received.topics()).containsExactly("smartkey/devices/box-1/events");
        } finally {
            close(box);
            backend.stop();
        }
    }

    @Test
    void boxCannotPublishOrListenOnTheTopicsOfAnotherBox() throws Exception {
        Received received = new Received(1);
        MqttConnection backend = productionBackend(received.router());
        MqttClient boxOne = device("box-1", BOX_ONE_PASSWORD);
        List<String> commandsSeenByBoxOne = new CopyOnWriteArrayList<>();
        CountDownLatch ownCommand = new CountDownLatch(1);
        try {
            //the acl drops the foreign message silently, the own one that follows proves the order
            publish(boxOne, "smartkey/devices/box-2/events", "{\"messageId\":\"impersonated\"}");
            publish(boxOne, "smartkey/devices/box-1/events", "{\"messageId\":\"own\"}");
            assertThat(received.await()).isTrue();
            assertThat(received.topics()).containsExactly("smartkey/devices/box-1/events");

            //the box role has no subscribe right on another box, the broker refuses it in the suback
            assertThatThrownBy(() -> boxOne.subscribe("smartkey/devices/box-2/commands", 1,
                    (topic, message) -> commandsSeenByBoxOne.add(topic)))
                    .isInstanceOf(MqttException.class)
                    .satisfies(error -> assertThat(((MqttException) error).getReasonCode()).isEqualTo(128));
            boxOne.subscribe("smartkey/devices/box-1/commands", 1, (topic, message) -> {
                commandsSeenByBoxOne.add(topic);
                ownCommand.countDown();
            });
            backend.publish("smartkey/devices/box-2/commands", "{\"commandId\":\"for-box-2\"}");
            backend.publish("smartkey/devices/box-1/commands", "{\"commandId\":\"for-box-1\"}");

            assertThat(ownCommand.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(commandsSeenByBoxOne).containsExactly("smartkey/devices/box-1/commands");
        } finally {
            close(boxOne);
            backend.stop();
        }
    }

    @Test
    void anonymousAndWrongCredentialsAreRejected() {
        assertThatThrownBy(() -> device(null, null)).isInstanceOf(MqttSecurityException.class);
        assertThatThrownBy(() -> device("box-1", "wrong-password")).isInstanceOf(MqttSecurityException.class);
        assertThatThrownBy(() -> device("box-1", BOX_TWO_PASSWORD)).isInstanceOf(MqttSecurityException.class);
    }

    @Test
    void disabledBoxCannotConnectAgainWhileOtherBoxesCan() throws Exception {
        accounts.upsertDevice("box-3", "box-three-test-password");
        close(device("box-3", "box-three-test-password"));

        accounts.disableDevice("box-3");

        assertThatThrownBy(() -> device("box-3", "box-three-test-password")).isInstanceOf(MqttSecurityException.class);
        close(device("box-1", BOX_ONE_PASSWORD));
    }

    @Test
    void plainTcpAndAnUntrustedCertificateAuthorityAreRejected() {
        String plainUrl = dynsec.plainUrl();
        assertThatThrownBy(() -> connect(plainUrl, "box-1", BOX_ONE_PASSWORD, null)).isInstanceOf(MqttException.class);

        assertThatThrownBy(() -> connect(tlsUrl, "box-1", BOX_ONE_PASSWORD, foreignTrustStore))
                .isInstanceOf(MqttException.class)
                .satisfies(error -> assertThat(causes(error)).hasAtLeastOneElementOfType(SSLException.class));
    }

    @Test
    void certificateIssuedForAnotherHostNameIsRejected() throws Exception {
        //the test certificate covers localhost and 127.0.0.1 only, the network address of the machine reaches the same port
        String hostName = java.net.InetAddress.getLocalHost().getHostAddress();
        int port = dynsec.container().getMappedPort(8883);
        org.junit.jupiter.api.Assumptions.assumeFalse(hostName.startsWith("127."), "the machine has only a loopback address");
        org.junit.jupiter.api.Assumptions.assumeTrue(reachable(hostName, port), "the mapped port is not reachable by network address");

        assertThatThrownBy(() -> connect("ssl://" + hostName + ":" + port, "box-1", BOX_ONE_PASSWORD, trustStore))
                .isInstanceOf(MqttException.class)
                .satisfies(error -> assertThat(causes(error)).hasAtLeastOneElementOfType(SSLException.class));
    }

    private boolean reachable(String host, int port) {
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(host, port), 2000);
            return true;
        } catch (java.io.IOException ex) {
            return false;
        }
    }

    @Test
    void backendRefusesPlainTcpAndAMissingTruststoreOutsideDevelopment() {
        MockEnvironment production = new MockEnvironment();
        production.setActiveProfiles("production");
        MqttConnection plain = new MqttConnection(properties("tcp://broker.example.test:1883", trustStore.toString()),
                org.mockito.Mockito.mock(DeviceMessageRouter.class), org.mockito.Mockito.mock(DeadLetterStore.class), production);
        assertThatThrownBy(plain::start).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mqtt over tls (ssl://) is required");

        MqttConnection missingStore = new MqttConnection(properties(tlsUrl, "does-not-exist.p12"),
                org.mockito.Mockito.mock(DeviceMessageRouter.class), org.mockito.Mockito.mock(DeadLetterStore.class), production);
        assertThatThrownBy(missingStore::start).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("truststore is not readable");
    }

    @Test
    void simulatorConnectsOverTlsWithItsOwnBoxAccount() throws Exception {
        Received received = new Received(1);
        MqttConnection backend = productionBackend(received.router());
        PahoTransport simulator = new PahoTransport(new SimulatorConfig(tlsUrl, "box-1", 2, "box-1", BOX_ONE_PASSWORD,
                trustStore.toString(), STORE_PASSWORD));
        try {
            simulator.connect();
            simulator.publish("smartkey/devices/box-1/events", "{\"messageId\":\"from-simulator\"}", false);

            assertThat(received.await()).isTrue();
        } finally {
            if (simulator.isConnected()) simulator.crash();
            backend.stop();
        }
    }

    private MqttConnection productionBackend(DeviceMessageRouter router) throws Exception {
        MockEnvironment production = new MockEnvironment();
        production.setActiveProfiles("production");
        MqttConnection backend = new MqttConnection(properties(tlsUrl, trustStore.toString()), router,
                org.mockito.Mockito.mock(DeadLetterStore.class), production);
        backend.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!backend.isSubscribed() && System.nanoTime() < deadline) Thread.sleep(25);
        assertThat(backend.isSubscribed()).isTrue();
        return backend;
    }

    private MqttProperties properties(String url, String truststore) {
        return new MqttProperties(true, url, "backend-" + UUID.randomUUID().toString().substring(0, 8),
                "smartkey-backend", BACKEND_PASSWORD, Duration.ofMillis(250), Duration.ofSeconds(5), truststore, STORE_PASSWORD);
    }

    private MqttClient device(String username, String password) throws MqttException {
        return connect(tlsUrl, username, password, trustStore);
    }

    private MqttClient connect(String url, String username, String password, Path truststore) throws MqttException {
        MqttClient client = new MqttClient(url, "client-" + UUID.randomUUID().toString().substring(0, 8), new MemoryPersistence());
        MqttConnectOptions options = new MqttConnectOptions();
        options.setConnectionTimeout(5);
        options.setCleanSession(true);
        if (username != null) {
            options.setUserName(username);
            options.setPassword(password.toCharArray());
        }
        if (truststore != null) {
            options.setSocketFactory(MqttTls.socketFactory(truststore.toString(), STORE_PASSWORD));
            options.setHttpsHostnameVerificationEnabled(true);
        }
        try {
            client.connect(options);
            return client;
        } catch (MqttException ex) {
            client.close();
            throw ex;
        }
    }

    private void publish(MqttClient client, String topic, String payload) throws MqttException {
        MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
        message.setQos(1);
        client.publish(topic, message);
    }

    private void close(MqttClient client) throws MqttException {
        if (client.isConnected()) client.disconnect();
        client.close();
    }

    private List<Throwable> causes(Throwable error) {
        List<Throwable> chain = new java.util.ArrayList<>();
        for (Throwable current = error; current != null && chain.size() < 20; current = current.getCause()) {
            chain.add(current);
        }
        return chain;
    }

    //event messages the mocked router got, retained status messages of earlier tests are ignored
    private record Received(List<String> topics, CountDownLatch latch) {
        Received(int expected) {
            this(new CopyOnWriteArrayList<>(), new CountDownLatch(expected));
        }

        DeviceMessageRouter router() {
            DeviceMessageRouter router = org.mockito.Mockito.mock(DeviceMessageRouter.class);
            doAnswer(invocation -> {
                String topic = invocation.getArgument(0);
                if (topic.endsWith("/events")) {
                    topics.add(topic);
                    latch.countDown();
                }
                return true;
            }).when(router).route(anyString(), anyString());
            return router;
        }

        boolean await() throws InterruptedException {
            return latch.await(15, TimeUnit.SECONDS);
        }
    }
}
