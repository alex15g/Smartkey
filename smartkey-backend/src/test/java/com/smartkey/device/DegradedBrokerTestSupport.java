package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DeviceCommandRepository;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.simulator.PahoTransport;
import com.smartkey.simulator.SimulatedKeyBox;
import com.smartkey.simulator.SimulatorConfig;
import com.smartkey.support.PostgresTestBase;

//the degraded mode tests (CT13) run the whole path: a real Mosquitto container, the backend connected to it
//and a box on the other side, either the simulator or a bare mqtt client that sends hand made messages
//the broker is anonymous because it is a throwaway test broker, nothing here is a production setting
@AutoConfigureMockMvc
@ActiveProfiles("development")
abstract class DegradedBrokerTestSupport extends PostgresTestBase {

    private static GenericContainer<?> broker;

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected KeyBoxRepository boxRepository;

    @Autowired
    protected DeviceCommandRepository commandRepository;

    private final List<Runnable> cleanups = new ArrayList<>();

    protected record Setup(String token, String cabinId, String keyBoxId, String deviceId) {
    }

    @DynamicPropertySource
    static void realBroker(DynamicPropertyRegistry registry) {
        startBroker();
        registry.add("smartkey.mqtt.enabled", () -> "true");
        registry.add("smartkey.mqtt.broker-url", DegradedBrokerTestSupport::brokerUrl);
        registry.add("smartkey.mqtt.client-id", () -> "smartkey-degraded-" + UUID.randomUUID().toString().substring(0, 8));
    }

    private static synchronized void startBroker() {
        if (broker == null) {
            broker = new GenericContainer<>("eclipse-mosquitto:2")
                    .withExposedPorts(1883)
                    .withCopyFileToContainer(MountableFile.forClasspathResource("mosquitto-test.conf"),
                            "/mosquitto/config/mosquitto.conf")
                    .withCommand("mosquitto -c /mosquitto/config/mosquitto.conf")
                    .waitingFor(Wait.forListeningPort());
            broker.start();
        }
    }

    protected static String brokerUrl() {
        return "tcp://" + broker.getHost() + ":" + broker.getMappedPort(1883);
    }

    //commands left open by older tests must not be picked up by the dispatcher of this one
    @BeforeEach
    void closeOpenCommands() {
        jdbc.update("update device_commands set status = 'EXPIRED' where status in ('PENDING', 'SENT')");
    }

    @AfterEach
    void closeConnections() {
        cleanups.forEach(Runnable::run);
        cleanups.clear();
    }

    //an owner with a cabin and a box with one slot, the device id is the same one the box connects with
    protected Setup newSetup() throws Exception {
        String token = createVerifiedOwnerToken();
        MvcResult cabin = mvc.perform(post("/api/cabins").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"cabana lac\",\"description\":\"langa lac\",\"capacity\":4,"
                                + "\"houseRules\":\"Fara fumat\",\"facilities\":[\"Wi-Fi\"],\"featured\":true}"))
                .andExpect(status().isCreated()).andReturn();
        String cabinId = readField(cabin, "id");
        String deviceId = "box-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult box = mvc.perform(post("/api/key-boxes").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"" + deviceId + "\",\"name\":\"main box\"}"))
                .andExpect(status().isCreated()).andReturn();
        String keyBoxId = readField(box, "id");
        mvc.perform(post("/api/key-boxes/" + keyBoxId + "/slots").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slotNumber\":1,\"cabinId\":\"" + cabinId + "\"}"))
                .andExpect(status().isCreated());
        return new Setup(token, cabinId, keyBoxId, deviceId);
    }

    //the simulated box talks to the real broker like the firmware will
    protected SimulatedKeyBox simulatedBox(Setup setup) throws Exception {
        SimulatorConfig config = new SimulatorConfig(brokerUrl(), setup.deviceId(), 2, null, null, null, null);
        PahoTransport transport = new PahoTransport(config);
        SimulatedKeyBox box = new SimulatedKeyBox(config, transport);
        cleanups.add(() -> {
            box.stop();
            try {
                transport.crash();
            } catch (Exception ex) {
                //the link may already be down
            }
        });
        return box;
    }

    //a bare client: it sends the messages the test writes by hand and keeps what it hears on the box topics
    protected final class BoxLine {

        private final String deviceId;
        private final MqttClient client;
        private final List<String> commands = new CopyOnWriteArrayList<>();
        private final List<String> reports = new CopyOnWriteArrayList<>();

        BoxLine(String deviceId) throws Exception {
            this.deviceId = deviceId;
            this.client = new MqttClient(brokerUrl(), "line-" + UUID.randomUUID().toString().substring(0, 8),
                    new MemoryPersistence());
            client.connect(new MqttConnectOptions());
            client.subscribe("smartkey/devices/" + deviceId + "/commands", 1, (topic, message) -> {
                String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
                //the backend sends a time command after every heartbeat, it is not what these tests count
                if (!"TIME".equals(objectMapper.readTree(payload).path("type").asText())) {
                    commands.add(payload);
                }
            });
            client.subscribe("smartkey/devices/" + deviceId + "/events", 1, (topic, message) -> {
                String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
                if (payload.contains(EventType.OFFLINE_CODE_USED.name())) {
                    reports.add(payload);
                }
            });
            cleanups.add(() -> {
                try {
                    if (client.isConnected()) {
                        client.disconnect();
                    }
                    client.close();
                } catch (Exception ex) {
                    //the connection is gone anyway
                }
            });
        }

        List<String> commands() {
            return commands;
        }

        //the offline use reports that crossed the broker, whoever published them
        List<String> reports() {
            return reports;
        }

        void status(String json) throws Exception {
            publish("status", json);
        }

        void event(EventType type, Integer slot, Instant occurredAt, Map<String, Object> extra) throws Exception {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("messageId", UUID.randomUUID().toString());
            node.put("type", type.name());
            if (slot != null) {
                node.put("slot", slot);
            }
            node.put("occurredAt", occurredAt.toString());
            extra.forEach((key, value) -> node.putPOJO(key, value));
            publish("events", node.toString());
        }

        void event(EventType type, Integer slot) throws Exception {
            event(type, slot, Instant.now(), Map.of());
        }

        void modeChanged(String mode) throws Exception {
            event(EventType.MODE_CHANGED, null, Instant.now(), Map.of("detail", mode));
        }

        void offlineUse(String codeRef, int slot, String outcome, Instant occurredAt) throws Exception {
            Map<String, Object> extra = new java.util.HashMap<>();
            if (codeRef != null) {
                extra.put("codeRef", codeRef);
            }
            extra.put("outcome", outcome);
            extra.put("syncVersion", 1);
            event(EventType.OFFLINE_CODE_USED, slot, occurredAt, extra);
        }

        void ack(UUID commandId, String status) throws Exception {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("messageId", UUID.randomUUID().toString());
            node.put("commandId", commandId.toString());
            node.put("status", status);
            publish("acks", node.toString());
        }

        void publishRaw(String channel, String payload) throws Exception {
            publish(channel, payload);
        }

        private void publish(String channel, String payload) throws Exception {
            MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
            message.setQos(1);
            client.publish("smartkey/devices/" + deviceId + "/" + channel, message);
        }
    }

    //messages of one publisher on one topic are handled in order, so once the marker is recorded
    //everything sent before it was handled too, which makes "nothing happened" checks reliable
    protected void awaitHandled(BoxLine line, Setup setup) throws Exception {
        int before = countEvents(setup, EventType.POWER_RESTORED);
        line.event(EventType.POWER_RESTORED, null);
        eventually(() -> assertThat(countEvents(setup, EventType.POWER_RESTORED)).isEqualTo(before + 1));
    }

    //the broker and the database are on other threads, so the checks wait for the result
    protected void eventually(ThrowingRunnable assertion) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (true) {
            try {
                assertion.run();
                return;
            } catch (AssertionError ex) {
                if (System.nanoTime() > deadline) {
                    throw ex;
                }
                Thread.sleep(100);
            }
        }
    }

    @FunctionalInterface
    protected interface ThrowingRunnable {
        void run() throws Exception;
    }

    //rest and database helpers

    protected ResultActions createCode(Setup setup, String body) throws Exception {
        return mvc.perform(post("/api/key-boxes/" + setup.keyBoxId() + "/slots/1/backup-codes")
                .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    protected ResultActions listCodes(Setup setup) throws Exception {
        return mvc.perform(get("/api/key-boxes/" + setup.keyBoxId() + "/backup-codes")
                .header("Authorization", "Bearer " + setup.token()));
    }

    protected KeyBox boxOf(Setup setup) {
        return boxRepository.findById(UUID.fromString(setup.keyBoxId())).orElseThrow();
    }

    protected List<DeviceCommand> syncsOf(Setup setup) {
        return commandRepository.findByKeyBoxIdOrderByCreatedAtDesc(UUID.fromString(setup.keyBoxId()),
                        org.springframework.data.domain.PageRequest.of(0, 20)).stream()
                .filter(command -> command.getType() == com.smartkey.device.domain.CommandType.SYNC_CODES).toList();
    }

    protected Map<String, Object> codeRow(String codeId) {
        return jdbc.queryForMap("select * from offline_codes where id = ?", UUID.fromString(codeId));
    }

    protected int countEvents(Setup setup, EventType type) {
        return jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and type = ?",
                Integer.class, UUID.fromString(setup.keyBoxId()), type.name());
    }

    protected int notificationCount(Setup setup, String category) {
        return jdbc.queryForObject("select count(*) from owner_notifications where owner_id = ? and category = ?",
                Integer.class, boxOf(setup).getOwnerId(), category);
    }

    protected List<String> auditDetails(Setup setup, String action) {
        return jdbc.queryForList("select detail from owner_audit_log where owner_id = ? and action = ?",
                String.class, boxOf(setup).getOwnerId(), action);
    }

    protected int deadLetters(Setup setup) {
        return jdbc.queryForObject("select count(*) from device_dead_letters where device_id = ?", Integer.class,
                setup.deviceId());
    }

    protected String readField(MvcResult result, String field) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get(field).asText();
    }
}
