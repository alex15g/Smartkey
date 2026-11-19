package com.smartkey.device.mqtt;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.device.service.CredentialBrokerException;
import com.smartkey.device.service.DeviceCredentialBroker;

import jakarta.annotation.PreDestroy;

//box accounts in the mosquitto dynamic security plugin, driven through its $CONTROL topic
//every box gets its own role with its own topics, so no acl depends on pattern substitution
@Component
@ConditionalOnProperty(prefix = "smartkey.mqtt.provisioning", name = "enabled", havingValue = "true")
public class DynamicSecurityBroker implements DeviceCredentialBroker {

    private static final Logger log = LoggerFactory.getLogger(DynamicSecurityBroker.class);
    private static final String CONTROL_TOPIC = "$CONTROL/dynamic-security/v1";
    private static final String RESPONSE_TOPIC = CONTROL_TOPIC + "/response";
    private static final List<Channel> BOX_SENDS = List.of(Channel.SCAN, Channel.ACKS, Channel.EVENTS, Channel.STATUS);

    private final MqttProperties mqtt;
    private final MqttProvisioningProperties properties;
    private final ObjectMapper mapper;
    private final Map<String, CompletableFuture<JsonNode>> waiting = new ConcurrentHashMap<>();
    private MqttClient client;

    public DynamicSecurityBroker(MqttProperties mqtt, MqttProvisioningProperties properties, ObjectMapper mapper) {
        if (properties.adminUsername() == null || properties.adminUsername().isBlank()
                || properties.adminPassword() == null || properties.adminPassword().isBlank()) {
            throw new IllegalStateException("smartkey.mqtt.provisioning needs the admin username and password");
        }
        this.mqtt = mqtt;
        this.properties = properties;
        this.mapper = mapper;
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public synchronized void upsertDevice(String deviceId, String password) {
        String role = roleName(deviceId);
        expectOk(send(createRole(role, deviceId)), "already exists");
        ObjectNode create = command("createClient").put("username", deviceId).put("password", password);
        create.putArray("roles").addObject().put("rolename", role);
        String error = send(create);
        if (error != null && error.contains("already exists")) {
            //rotation or a retry after a lost answer: same account, new password
            expectOk(send(command("setClientPassword").put("username", deviceId).put("password", password)), null);
        } else {
            expectOk(error, null);
        }
        expectOk(send(command("enableClient").put("username", deviceId)), null);
    }

    @Override
    public synchronized void disableDevice(String deviceId) {
        expectOk(send(command("disableClient").put("username", deviceId)), "not found");
    }

    @PreDestroy
    synchronized void close() {
        try {
            if (client != null && client.isConnected()) client.disconnect();
            if (client != null) client.close();
        } catch (MqttException ex) {
            log.warn("provisioning connection did not close cleanly");
        }
    }

    private ObjectNode createRole(String role, String deviceId) {
        ObjectNode create = command("createRole").put("rolename", role);
        ArrayNode acls = create.putArray("acls");
        for (Channel channel : BOX_SENDS) {
            acl(acls, "publishClientSend", Topics.of(deviceId, channel));
        }
        acl(acls, "subscribeLiteral", Topics.commands(deviceId));
        acl(acls, "publishClientReceive", Topics.commands(deviceId));
        return create;
    }

    private void acl(ArrayNode acls, String type, String topic) {
        acls.addObject().put("acltype", type).put("topic", topic).put("priority", 0).put("allow", true);
    }

    private ObjectNode command(String name) {
        return mapper.createObjectNode().put("command", name);
    }

    //returns the error text of the answer, or null when the broker accepted the command
    private String send(ObjectNode command) {
        String correlation = UUID.randomUUID().toString();
        command.put("correlationData", correlation);
        ObjectNode envelope = mapper.createObjectNode();
        envelope.putArray("commands").add(command);
        CompletableFuture<JsonNode> answer = new CompletableFuture<>();
        waiting.put(correlation, answer);
        try {
            MqttMessage message = new MqttMessage(envelope.toString().getBytes(StandardCharsets.UTF_8));
            message.setQos(1);
            connected().publish(CONTROL_TOPIC, message);
            JsonNode response = answer.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
            return response.hasNonNull("error") ? response.get("error").asText() : null;
        } catch (TimeoutException ex) {
            throw new CredentialBrokerException("BROKER_TIMEOUT");
        } catch (MqttException ex) {
            dropConnection();
            throw new CredentialBrokerException("BROKER_UNAVAILABLE");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new CredentialBrokerException("BROKER_UNAVAILABLE");
        } catch (Exception ex) {
            throw new CredentialBrokerException("BROKER_UNAVAILABLE");
        } finally {
            waiting.remove(correlation);
        }
    }

    private void expectOk(String error, String acceptedError) {
        if (error == null || (acceptedError != null && error.contains(acceptedError))) {
            return;
        }
        //the broker error text names the command problem, never the password
        log.warn("dynamic security refused a command: {}", error);
        throw new CredentialBrokerException("BROKER_REJECTED");
    }

    private MqttClient connected() throws MqttException {
        if (client != null && client.isConnected()) {
            return client;
        }
        dropConnection();
        MqttClient fresh = new MqttClient(mqtt.brokerUrl(), properties.clientId(), new MemoryPersistence());
        fresh.setTimeToWait(properties.timeout().toMillis());
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setAutomaticReconnect(false);
        options.setConnectionTimeout((int) Math.max(1, properties.timeout().toSeconds()));
        options.setUserName(properties.adminUsername());
        options.setPassword(properties.adminPassword().toCharArray());
        if (MqttTls.isTls(mqtt.brokerUrl())) {
            options.setSocketFactory(MqttTls.socketFactory(mqtt.truststorePath(), mqtt.truststorePassword()));
            options.setHttpsHostnameVerificationEnabled(true);
        }
        try {
            fresh.connect(options);
            fresh.subscribe(RESPONSE_TOPIC, 1, (topic, message) -> complete(message));
        } catch (MqttException ex) {
            fresh.close();
            throw ex;
        }
        client = fresh;
        return client;
    }

    private void complete(MqttMessage message) {
        try {
            JsonNode responses = mapper.readTree(message.getPayload()).path("responses");
            for (JsonNode response : responses) {
                CompletableFuture<JsonNode> answer = waiting.get(response.path("correlationData").asText(""));
                if (answer != null) answer.complete(response);
            }
        } catch (Exception ex) {
            log.warn("unreadable dynamic security response ignored");
        }
    }

    private void dropConnection() {
        if (client == null) return;
        try {
            if (client.isConnected()) client.disconnectForcibly(0, 0, false);
            client.close();
        } catch (MqttException ex) {
            log.debug("stale provisioning connection closed with an error");
        }
        client = null;
    }

    static String roleName(String deviceId) {
        return "smartkey-box-" + deviceId;
    }
}
