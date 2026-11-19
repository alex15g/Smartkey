package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.MqttSecurityException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartkey.device.mqtt.MqttTls;
import com.smartkey.support.DynsecTestBroker;
import com.smartkey.support.TestCertificates;

//api, database and the real production broker together: issue, rotate and revoke the account of a key box
class DeviceMqttCredentialsIntegrationTest extends DeviceTestSupport {

    private static DynsecTestBroker broker;

    @DynamicPropertySource
    static void provisioning(DynamicPropertyRegistry registry) throws Exception {
        broker = DynsecTestBroker.start();
        registry.add("smartkey.mqtt.broker-url", broker::tlsUrl);
        registry.add("smartkey.mqtt.truststore-path", () -> broker.trustStore().toString());
        registry.add("smartkey.mqtt.truststore-password", () -> TestCertificates.STORE_PASSWORD);
        registry.add("smartkey.mqtt.provisioning.enabled", () -> "true");
        registry.add("smartkey.mqtt.provisioning.admin-username", () -> DynsecTestBroker.ADMIN_USER);
        registry.add("smartkey.mqtt.provisioning.admin-password", () -> DynsecTestBroker.ADMIN_PASSWORD);
        registry.add("smartkey.mqtt.provisioning.timeout", () -> "2s");
    }

    @Test
    void registrationIssuesUniqueCredentialsThatOnlyWorkForTheirOwnBox() throws Exception {
        String token = createVerifiedOwnerToken();
        String boxA = newDeviceId();
        String boxB = newDeviceId();
        JsonNode first = register(token, boxA);
        JsonNode second = register(token, boxB);
        String passwordA = first.at("/mqttCredentials/password").asText();
        String passwordB = second.at("/mqttCredentials/password").asText();

        assertThat(first.at("/mqttCredentials/username").asText()).isEqualTo(boxA);
        assertThat(first.at("/mqttCredentials/version").asInt()).isEqualTo(1);
        assertThat(passwordA).hasSizeGreaterThanOrEqualTo(32).isNotEqualTo(passwordB);
        Map<String, Object> row = jdbc.queryForMap("select * from device_mqtt_credentials where device_id = ?", boxA);
        assertThat(row).containsEntry("status", "ACTIVE").containsEntry("version", 1);
        assertThat(row.toString()).doesNotContain(passwordA);

        close(connect(boxA, passwordA));
        assertThatThrownBy(() -> connect(boxA, passwordB)).isInstanceOf(MqttSecurityException.class);
        assertThatThrownBy(() -> connect(boxA, "wrong-password")).isInstanceOf(MqttSecurityException.class);
        assertThatThrownBy(() -> connect(null, null)).isInstanceOf(MqttSecurityException.class);

        mvc.perform(get("/api/key-boxes/" + first.get("id").asText() + "/mqtt-credentials")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.password").doesNotExist());
        mvc.perform(get("/api/key-boxes").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].mqttCredentials").doesNotExist());
    }

    @Test
    void provisionedBoxReachesOnlyItsOwnTopics() throws Exception {
        String token = createVerifiedOwnerToken();
        String boxA = newDeviceId();
        String boxB = newDeviceId();
        String passwordA = register(token, boxA).at("/mqttCredentials/password").asText();
        register(token, boxB);
        List<String> seenByBackend = new CopyOnWriteArrayList<>();
        CountDownLatch ownEvent = new CountDownLatch(1);
        MqttClient backend = connect(DynsecTestBroker.BACKEND_USER, DynsecTestBroker.BACKEND_PASSWORD);
        backend.subscribe("smartkey/devices/+/events", 1, (topic, message) -> {
            seenByBackend.add(topic);
            if (topic.contains(boxA)) ownEvent.countDown();
        });
        MqttClient deviceA = connect(boxA, passwordA);
        try {
            publish(deviceA, "smartkey/devices/" + boxB + "/events");
            publish(deviceA, "smartkey/devices/" + boxA + "/events");

            assertThat(ownEvent.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(seenByBackend).containsExactly("smartkey/devices/" + boxA + "/events");
            assertThatThrownBy(() -> deviceA.subscribe("smartkey/devices/" + boxB + "/commands", 1))
                    .isInstanceOf(MqttException.class);
        } finally {
            close(deviceA);
            close(backend);
        }
    }

    @Test
    void rotationGivesANewPasswordAndEndsEverySessionOfTheOldOne() throws Exception {
        String token = createVerifiedOwnerToken();
        String box = newDeviceId();
        JsonNode registered = register(token, box);
        String oldPassword = registered.at("/mqttCredentials/password").asText();
        String keyBoxId = registered.get("id").asText();
        CountDownLatch disconnected = new CountDownLatch(1);
        MqttClient openSession = connect(box, oldPassword);
        openSession.setCallback(new LostCallback(disconnected));

        JsonNode rotated = issue(token, keyBoxId);
        String newPassword = rotated.get("password").asText();

        assertThat(rotated.get("version").asInt()).isEqualTo(2);
        assertThat(newPassword).isNotEqualTo(oldPassword);
        //dynamic security drops the session opened with the old password, nothing keeps working with it
        assertThat(disconnected.await(10, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> connect(box, oldPassword)).isInstanceOf(MqttSecurityException.class);
        close(connect(box, newPassword));
        openSession.close();
        assertThat(jdbc.queryForObject("select version from device_mqtt_credentials where device_id = ?", Integer.class, box))
                .isEqualTo(2);
    }

    //r-1: the broker already accepted the new password when the database commit fails, so the password is lost
    //the recovery that is accepted for the mvp (dec-08) is to issue the credentials again
    @Test
    void failedDatabaseCommitAfterTheBrokerConfirmedLeavesTheRowUnchangedAndANewIssueRecovers() throws Exception {
        String token = createVerifiedOwnerToken();
        String box = newDeviceId();
        JsonNode registered = register(token, box);
        String oldPassword = registered.at("/mqttCredentials/password").asText();
        String keyBoxId = registered.get("id").asText();
        Map<String, Object> before = jdbc.queryForMap("select * from device_mqtt_credentials where device_id = ?", box);
        CountDownLatch disconnected = new CountDownLatch(1);
        MqttClient openSession = connect(box, oldPassword);
        openSession.setCallback(new LostCallback(disconnected));

        //a deferred trigger fails only at commit time, after upsertDevice has returned
        failCommitOfCredentialsFor(box);
        try {
            assertThatThrownBy(() -> mvc.perform(post("/api/key-boxes/" + keyBoxId + "/mqtt-credentials")
                    .header("Authorization", "Bearer " + token))).hasStackTraceContaining("forced commit failure");
        } finally {
            dropCommitFailureFor(box);
        }

        //the broker switched to the lost password: the open session ends and the old password is rejected
        assertThat(disconnected.await(10, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> connect(box, oldPassword)).isInstanceOf(MqttSecurityException.class);
        assertThat(jdbc.queryForMap("select * from device_mqtt_credentials where device_id = ?", box)).isEqualTo(before);
        //only the issue made at registration is audited, the failed issue adds nothing
        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log where entity_id = ? and action = 'MQTT_CREDENTIALS_ISSUED'",
                Integer.class, UUID.fromString(keyBoxId))).isEqualTo(1);

        String recovered = issue(token, keyBoxId).get("password").asText();

        assertThat(recovered).isNotEqualTo(oldPassword);
        close(connect(box, recovered));
        assertThatThrownBy(() -> connect(box, oldPassword)).isInstanceOf(MqttSecurityException.class);
        Map<String, Object> after = jdbc.queryForMap("select * from device_mqtt_credentials where device_id = ?", box);
        assertThat(after).containsEntry("status", "ACTIVE").containsEntry("version", 2);
        assertThat(after.get("last_error")).isNull();
        openSession.close();
    }

    private void failCommitOfCredentialsFor(String deviceId) {
        jdbc.execute("create or replace function test_fail_credentials_commit() returns trigger as $$ "
                + "begin raise exception 'forced commit failure'; end; $$ language plpgsql");
        jdbc.execute("create constraint trigger test_fail_commit_" + triggerSuffix(deviceId)
                + " after update on device_mqtt_credentials deferrable initially deferred for each row "
                + "when (new.device_id = '" + deviceId + "') execute function test_fail_credentials_commit()");
    }

    private void dropCommitFailureFor(String deviceId) {
        jdbc.execute("drop trigger if exists test_fail_commit_" + triggerSuffix(deviceId) + " on device_mqtt_credentials");
    }

    private static String triggerSuffix(String deviceId) {
        return deviceId.replaceAll("[^A-Za-z0-9]", "_").toLowerCase();
    }

    @Test
    void revocationClosesTheOpenSessionBlocksReconnectsAndCanBeUndoneByANewIssue() throws Exception {
        String token = createVerifiedOwnerToken();
        String box = newDeviceId();
        JsonNode registered = register(token, box);
        String password = registered.at("/mqttCredentials/password").asText();
        String keyBoxId = registered.get("id").asText();
        CountDownLatch disconnected = new CountDownLatch(1);
        MqttClient session = connect(box, password);
        session.setCallback(new LostCallback(disconnected));

        mvc.perform(delete("/api/key-boxes/" + keyBoxId + "/mqtt-credentials").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        assertThat(disconnected.await(10, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> connect(box, password)).isInstanceOf(MqttSecurityException.class);
        assertThat(jdbc.queryForObject("select status from device_mqtt_credentials where device_id = ?", String.class, box))
                .isEqualTo("REVOKED");
        //revoking again is harmless
        mvc.perform(delete("/api/key-boxes/" + keyBoxId + "/mqtt-credentials").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        String fresh = issue(token, keyBoxId).get("password").asText();
        close(connect(box, fresh));
        assertThatThrownBy(() -> connect(box, password)).isInstanceOf(MqttSecurityException.class);
        assertThat(jdbc.queryForObject("select status from device_mqtt_credentials where device_id = ?", String.class, box))
                .isEqualTo("ACTIVE");
        session.close();
    }

    @Test
    void brokerOutageKeepsTheWorkingPasswordAndEveryCallCanBeRepeated() throws Exception {
        String token = createVerifiedOwnerToken();
        String box = newDeviceId();
        JsonNode registered = register(token, box);
        String password = registered.at("/mqttCredentials/password").asText();
        String keyBoxId = registered.get("id").asText();
        String pendingBox = newDeviceId();
        JsonNode pending;

        broker.pause();
        try {
            mvc.perform(post("/api/key-boxes/" + keyBoxId + "/mqtt-credentials").header("Authorization", "Bearer " + token))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.title").value("mqtt broker unavailable"));
            mvc.perform(delete("/api/key-boxes/" + keyBoxId + "/mqtt-credentials").header("Authorization", "Bearer " + token))
                    .andExpect(status().isServiceUnavailable());
            //registration still succeeds, the account stays pending until it can be issued
            pending = register(token, pendingBox);
        } finally {
            broker.unpause();
        }

        Map<String, Object> row = jdbc.queryForMap("select * from device_mqtt_credentials where device_id = ?", box);
        assertThat(row).containsEntry("status", "ACTIVE").containsEntry("version", 1);
        assertThat((String) row.get("last_error")).startsWith("BROKER_");
        close(connect(box, password));
        assertThat(pending.get("mqttCredentials").isNull()).isTrue();
        assertThat(jdbc.queryForObject("select status from device_mqtt_credentials where device_id = ?", String.class,
                pendingBox)).isEqualTo("PENDING");

        String rotated = issue(token, keyBoxId).get("password").asText();
        close(connect(box, rotated));
        String recovered = issue(token, pending.get("id").asText()).get("password").asText();
        close(connect(pendingBox, recovered));
        assertThat(jdbc.queryForObject("select last_error from device_mqtt_credentials where device_id = ?", String.class, box))
                .isNull();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void credentialsStayWithTheirOwnerAndThePasswordIsNeverStoredOrLogged(CapturedOutput output) throws Exception {
        String token = createVerifiedOwnerToken();
        String box = newDeviceId();
        JsonNode registered = register(token, box);
        String keyBoxId = registered.get("id").asText();
        String password = registered.at("/mqttCredentials/password").asText();
        String rotated = issue(token, keyBoxId).get("password").asText();
        String intruder = createVerifiedOwnerToken();

        mvc.perform(get("/api/key-boxes/" + keyBoxId + "/mqtt-credentials").header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/key-boxes/" + keyBoxId + "/mqtt-credentials").header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/key-boxes/" + keyBoxId + "/mqtt-credentials").header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/key-boxes/" + keyBoxId + "/mqtt-credentials")).andExpect(status().isUnauthorized());

        close(connect(box, rotated));
        assertThat(output.getAll()).doesNotContain(password, rotated);
        String audit = String.join("|", jdbc.queryForList("select action || ':' || coalesce(detail, '') from owner_audit_log "
                + "where entity_id = ?", String.class, UUID.fromString(keyBoxId)));
        assertThat(audit).contains("MQTT_CREDENTIALS_ISSUED:version=2").doesNotContain(password, rotated);
    }

    private JsonNode register(String token, String deviceId) throws Exception {
        String body = mvc.perform(post("/api/key-boxes").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"" + deviceId + "\",\"name\":\"main box\"}"))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private JsonNode issue(String token, String keyBoxId) throws Exception {
        String body = mvc.perform(post("/api/key-boxes/" + keyBoxId + "/mqtt-credentials").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private MqttClient connect(String username, String password) throws MqttException {
        MqttClient client = new MqttClient(broker.tlsUrl(), "test-" + UUID.randomUUID().toString().substring(0, 8),
                new MemoryPersistence());
        MqttConnectOptions options = new MqttConnectOptions();
        options.setConnectionTimeout(5);
        options.setCleanSession(true);
        options.setSocketFactory(MqttTls.socketFactory(broker.trustStore().toString(), TestCertificates.STORE_PASSWORD));
        options.setHttpsHostnameVerificationEnabled(true);
        if (username != null) {
            options.setUserName(username);
            options.setPassword(password.toCharArray());
        }
        try {
            client.connect(options);
            return client;
        } catch (MqttException ex) {
            client.close();
            throw ex;
        }
    }

    private void publish(MqttClient client, String topic) throws MqttException {
        MqttMessage message = new MqttMessage("{\"messageId\":\"x\"}".getBytes(StandardCharsets.UTF_8));
        message.setQos(1);
        client.publish(topic, message);
    }

    private void close(MqttClient client) throws MqttException {
        if (client.isConnected()) client.disconnect();
        client.close();
    }

    private record LostCallback(CountDownLatch latch) implements MqttCallback {
        @Override
        public void connectionLost(Throwable cause) {
            latch.countDown();
        }

        @Override
        public void messageArrived(String topic, MqttMessage message) {
        }

        @Override
        public void deliveryComplete(IMqttDeliveryToken token) {
        }
    }
}
