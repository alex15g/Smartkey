package com.smartkey.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.service.Pbkdf2Verifier;

class SimulatedKeyBoxTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void duplicateCommandRepeatsItsOriginalAcknowledgement() throws Exception {
        List<String> acknowledgements = new ArrayList<>();
        SimulatorTransport transport = transport(acknowledgements);
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null, null, null), transport);
        box.setDropAcks(true);
        String command = command("command-1", "UNLOCK", Instant.now().plusSeconds(30));

        box.onCommand(command);
        box.setDropAcks(false);
        box.onCommand(command);
        box.onCommand(command);

        assertThat(acknowledgements).hasSize(2);
        assertThat(field(acknowledgements.get(0), "status")).isEqualTo("OK");
        assertThat(field(acknowledgements.get(1), "status")).isEqualTo("OK");
        box.stop();
    }

    @Test
    void ownerUnlockWithoutPhaseUnlocksTheSlot() throws Exception {
        List<String> acknowledgements = new ArrayList<>();
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null, null, null),
                transport(acknowledgements));

        box.onCommand("""
                {"commandId":"command-owner","type":"UNLOCK","slot":1,"source":"OWNER","expiresAt":"%s"}
                """.formatted(Instant.now().plusSeconds(30)));

        assertThat(field(acknowledgements.get(0), "status")).isEqualTo("OK");
        assertThat(box.describe()).contains("unlockedSlots=[1]");
        box.stop();
    }

    @Test
    void cardTapIsSentAsAnRfidScanWithoutTheUidInTheConsoleText() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null, null, null), transport);
        box.connect();
        java.io.ByteArrayOutputStream console = new java.io.ByteArrayOutputStream();
        java.io.PrintStream original = System.out;
        System.setOut(new java.io.PrintStream(console));
        try {
            box.rfidScan(2, "04A1B2C3");
        } finally {
            System.setOut(original);
        }

        JsonNode scan = lastOn(transport, "/scan");
        assertThat(scan.get("type").asText()).isEqualTo("RFID");
        assertThat(scan.get("slot").asInt()).isEqualTo(2);
        assertThat(scan.get("uid").asText()).isEqualTo("04A1B2C3");
        assertThat(scan.has("code")).isFalse();
        assertThat(scan.get("messageId").asText()).isNotBlank();
        assertThat(console.toString()).contains("card scan sent").doesNotContain("04A1B2C3");
        box.stop();
    }

    @Test
    void cardTapWhileTheLinkIsDownSendsNothingBecauseCardsAreNotCheckedLocally() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null, null, null), transport);
        box.connect();
        box.crash();

        box.rfidScan(1, "04A1B2C3");

        assertThat(transport.messages).noneMatch(message -> message.contains("/scan"));
        assertThat(box.describe()).contains("unlockedSlots=[]");
        box.stop();
    }

    @Test
    void staffUnlockWithoutPhaseUnlocksTheSlotAndIsAcknowledged() throws Exception {
        List<String> acknowledgements = new ArrayList<>();
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null, null, null),
                transport(acknowledgements));

        box.onCommand("""
                {"commandId":"command-staff","type":"UNLOCK","slot":1,"source":"STAFF","expiresAt":"%s"}
                """.formatted(Instant.now().plusSeconds(30)));

        assertThat(field(acknowledgements.get(0), "status")).isEqualTo("OK");
        assertThat(box.describe()).contains("unlockedSlots=[1]");
        box.stop();
    }

    @Test
    void timeFromTheBackendIsIgnoredWithoutAnAcknowledgement() throws Exception {
        List<String> acknowledgements = new ArrayList<>();
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null, null, null),
                transport(acknowledgements));

        box.onCommand("{\"commandId\":\"" + UUID.randomUUID() + "\",\"type\":\"TIME\",\"epochSeconds\":1796000000}");

        assertThat(acknowledgements).isEmpty();
        assertThat(box.describe()).contains("unlockedSlots=[]");
        box.stop();
    }

    @Test
    void expiredCommandIsRejectedAndNeverExecuted() throws Exception {
        List<String> acknowledgements = new ArrayList<>();
        Instant now = Instant.parse("2026-11-12T10:00:00Z");
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null, null, null),
                transport(acknowledgements), Clock.fixed(now, ZoneOffset.UTC));

        box.onCommand(command("command-2", "UNLOCK", now));

        assertThat(field(acknowledgements.get(0), "status")).isEqualTo("REJECTED");
        assertThat(field(acknowledgements.get(0), "reason")).isEqualTo("expired");
        assertThat(box.describe()).contains("unlockedSlots=[]");
        box.stop();
    }

    @Test
    void physicalEventsAreBufferedDuringCrashAndSentAfterReconnect() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null, null, null),
                transport);
        box.connect();
        transport.messages.clear();

        box.crash();
        box.boxEvent("TAMPER", "cover opened");

        assertThat(transport.messages).isEmpty();
        box.connect();

        assertThat(transport.messages).anySatisfy(message -> {
            assertThat(message).contains("/events").contains("TAMPER").contains("cover opened");
        });
        box.stop();
    }

    @Test
    void statusAndModeEventsIncludeTheCurrentDeviceState() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null, null, null),
                transport);
        box.connect();
        assertThat(transport.messages).anySatisfy(message ->
                assertThat(message).contains("/status").contains("sim-1.0.0"));

        box.changeMode("DEGRADED");
        assertThat(box.describe()).contains("mode=DEGRADED");
        assertThat(transport.messages).anySatisfy(message ->
                assertThat(message).contains("/events").contains("MODE_CHANGED").contains("DEGRADED"));
        box.stop();
    }

    @Test
    void connectStatusCarriesTheSensorSnapshotAndTheHeartbeatDoesNot() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        SimulatedKeyBox box = new SimulatedKeyBox(config(), transport);

        box.connect();
        JsonNode connectStatus = lastOn(transport, "/status");
        assertThat(transport.retained).containsExactly(true);
        assertThat(connectStatus.get("slots")).hasSize(2);
        assertThat(connectStatus.get("slots").get(0).get("slot").asInt()).isEqualTo(1);
        assertThat(connectStatus.get("slots").get(0).get("doorOpen").asBoolean()).isFalse();
        assertThat(connectStatus.get("slots").get(0).get("keyPresent").asBoolean()).isTrue();

        box.sendHeartbeat();
        JsonNode heartbeat = lastOn(transport, "/status");
        assertThat(heartbeat.has("slots")).isFalse();
        assertThat(heartbeat.get("online").asBoolean()).isTrue();
        box.stop();
    }

    @Test
    void snapshotFollowsThePhysicalEventsAndTheSilentSensorChanges() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        SimulatedKeyBox box = new SimulatedKeyBox(config(), transport);
        box.doorOpened(1);
        box.keyRemoved(1);
        box.doorClosed(1);
        assertThat(box.setSensors(2, true, false)).isTrue();
        assertThat(box.setSensors(9, true, false)).isFalse();

        box.connect();

        JsonNode slots = lastOn(transport, "/status").get("slots");
        assertThat(slots.get(0).get("doorOpen").asBoolean()).isFalse();
        assertThat(slots.get(0).get("keyPresent").asBoolean()).isFalse();
        assertThat(slots.get(1).get("doorOpen").asBoolean()).isTrue();
        assertThat(slots.get(1).get("keyPresent").asBoolean()).isFalse();
        assertThat(box.describe()).contains("1:door=closed,key=out").contains("2:door=open,key=out");
        box.stop();
    }

    @Test
    void keptEventsAreSentBeforeTheSnapshotAfterAReconnect() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        SimulatedKeyBox box = new SimulatedKeyBox(config(), transport);
        box.connect();
        box.crash();
        box.doorOpened(1);
        box.keyRemoved(1);
        transport.messages.clear();

        box.connect();

        assertThat(transport.messages).hasSize(3);
        assertThat(transport.messages.get(0)).contains("/events").contains("DOOR_OPENED");
        assertThat(transport.messages.get(1)).contains("/events").contains("KEY_REMOVED");
        assertThat(transport.messages.get(2)).contains("/status").contains("\"slots\"");
        box.stop();
    }

    @Test
    void storedCodeListLetsAnOfflineCodeOpenTheSlotOnceAndIsReportedAfterReconnect() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        SimulatedKeyBox box = new SimulatedKeyBox(config(), transport);
        UUID codeRef = UUID.randomUUID();

        box.onCommand(sync("sync-1", 1, entry(codeRef, 1, "12345678", Instant.now().plusSeconds(3600))));

        assertThat(lastAck(transport).get("status").asText()).isEqualTo("OK");
        assertThat(box.describe()).contains("codes=1").contains("codesVersion=1");
        assertThat(box.offlineScan(1, "12345678")).isTrue();
        assertThat(box.describe()).contains("unlockedSlots=[1]");
        assertThat(box.offlineScan(1, "12345678")).isFalse();
        assertThat(transport.messages).noneMatch(message -> message.contains("/events"));

        box.connect();

        String report = transport.messages.stream().filter(message -> message.contains("/events")).findFirst()
                .orElseThrow();
        JsonNode event = mapper.readTree(report.substring(report.indexOf(' ') + 1));
        assertThat(event.get("type").asText()).isEqualTo("OFFLINE_CODE_USED");
        assertThat(event.get("codeRef").asText()).isEqualTo(codeRef.toString());
        assertThat(event.get("slot").asInt()).isEqualTo(1);
        assertThat(event.get("outcome").asText()).isEqualTo("GRANTED");
        assertThat(event.get("syncVersion").asLong()).isEqualTo(1);
        assertThat(event.has("code")).isFalse();
        assertThat(report).doesNotContain("12345678");
        box.stop();
    }

    @Test
    void wrongPinWrongSlotAndExpiredCodeStayLocked() throws Exception {
        SimulatedKeyBox box = new SimulatedKeyBox(config(), new RecordingTransport());
        box.onCommand(sync("sync-1", 1, entry(UUID.randomUUID(), 1, "12345678", Instant.now().plusSeconds(3600))));

        assertThat(box.offlineScan(1, "12345679")).isFalse();
        assertThat(box.offlineScan(2, "12345678")).isFalse();
        assertThat(box.describe()).contains("unlockedSlots=[]");

        SimulatedKeyBox expired = new SimulatedKeyBox(config(), new RecordingTransport(),
                Clock.fixed(Instant.now().plusSeconds(7200), ZoneOffset.UTC));
        expired.onCommand(sync("sync-2", 1, entry(UUID.randomUUID(), 1, "12345678", Instant.now().plusSeconds(3600))));
        assertThat(expired.offlineScan(1, "12345678")).isFalse();
        box.stop();
        expired.stop();
    }

    @Test
    void olderListIsAcknowledgedButIgnoredAndNewerListReplacesTheStoredOne() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        SimulatedKeyBox box = new SimulatedKeyBox(config(), transport);
        Instant until = Instant.now().plusSeconds(3600);
        box.onCommand(sync("sync-2", 2, entry(UUID.randomUUID(), 1, "11111111", until)));

        box.onCommand(sync("sync-1", 1, entry(UUID.randomUUID(), 1, "22222222", until)));

        assertThat(lastAck(transport).get("status").asText()).isEqualTo("OK");
        assertThat(box.describe()).contains("codesVersion=2");
        assertThat(box.offlineScan(1, "22222222")).isFalse();

        box.onCommand(sync("sync-3", 3, entry(UUID.randomUUID(), 1, "33333333", until)));

        assertThat(box.describe()).contains("codes=1").contains("codesVersion=3");
        assertThat(box.offlineScan(1, "11111111")).isFalse();
        assertThat(box.offlineScan(1, "33333333")).isTrue();
        box.stop();
    }

    @Test
    void consumedCodeStaysConsumedWhileListedAndIsForgottenWhenDropped() throws Exception {
        SimulatedKeyBox box = new SimulatedKeyBox(config(), new RecordingTransport());
        Instant until = Instant.now().plusSeconds(3600);
        UUID codeRef = UUID.randomUUID();
        ObjectNode same = entry(codeRef, 1, "12345678", until);
        box.onCommand(sync("sync-1", 1, same));
        assertThat(box.offlineScan(1, "12345678")).isTrue();

        //the backend did not hear about the use yet and still lists the code
        box.onCommand(sync("sync-2", 2, same));
        assertThat(box.offlineScan(1, "12345678")).isFalse();

        box.onCommand(sync("sync-3", 3));
        assertThat(box.describe()).contains("codes=0");
        box.onCommand(sync("sync-4", 4, same));
        assertThat(box.offlineScan(1, "12345678")).isTrue();
        box.stop();
    }

    @Test
    void invalidListIsRefusedAndTheStoredListIsKept() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        SimulatedKeyBox box = new SimulatedKeyBox(config(), transport);
        Instant until = Instant.now().plusSeconds(3600);
        box.onCommand(sync("sync-1", 1, entry(UUID.randomUUID(), 1, "12345678", until)));
        ObjectNode broken = entry(UUID.randomUUID(), 1, "87654321", until);
        broken.put("algorithm", "MD5");

        box.onCommand(sync("sync-2", 2, broken));

        assertThat(lastAck(transport).get("status").asText()).isEqualTo("REJECTED");
        assertThat(box.describe()).contains("codes=1").contains("codesVersion=1");
        assertThat(box.offlineScan(1, "12345678")).isTrue();
        box.stop();
    }

    @Test
    void onlineBoxLeavesTheDecisionToTheBackendUnlessItIsDegraded() throws Exception {
        SimulatedKeyBox box = new SimulatedKeyBox(config(), new RecordingTransport());
        box.onCommand(sync("sync-1", 1, entry(UUID.randomUUID(), 1, "12345678", Instant.now().plusSeconds(3600))));
        box.connect();

        assertThat(box.offlineScan(1, "12345678")).isFalse();

        box.changeMode("DEGRADED");
        assertThat(box.offlineScan(1, "12345678")).isTrue();
        box.stop();
    }

    private SimulatorConfig config() {
        return new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null, null, null);
    }

    //the verifier is made like the backend makes it, the box only checks it
    private ObjectNode entry(UUID codeRef, int slot, String pin, Instant validUntil) {
        Pbkdf2Verifier.Verifier verifier = Pbkdf2Verifier.create("box-1", slot, pin, 1000);
        ObjectNode node = mapper.createObjectNode();
        node.put("codeRef", codeRef.toString());
        node.put("slot", slot);
        node.put("kind", "BACKUP");
        node.put("algorithm", "PBKDF2-HMAC-SHA256");
        node.put("iterations", verifier.iterations());
        node.put("salt", verifier.salt());
        node.put("hash", verifier.hash());
        node.put("validFrom", Instant.now().minusSeconds(60).toString());
        node.put("validUntil", validUntil.toString());
        return node;
    }

    private String sync(String id, long version, ObjectNode... entries) {
        ObjectNode node = mapper.createObjectNode();
        node.put("commandId", id);
        node.put("type", "SYNC_CODES");
        node.put("version", version);
        node.put("expiresAt", Instant.now().plusSeconds(10_000).toString());
        var codes = node.putArray("codes");
        for (ObjectNode entry : entries) {
            codes.add(entry);
        }
        return node.toString();
    }

    private JsonNode lastOn(RecordingTransport transport, String channel) throws Exception {
        String message = transport.messages.stream().filter(item -> item.contains(channel))
                .reduce((first, second) -> second).orElseThrow();
        return mapper.readTree(message.substring(message.indexOf(' ') + 1));
    }

    private JsonNode lastAck(RecordingTransport transport) throws Exception {
        String ack = transport.messages.stream().filter(message -> message.contains("/acks"))
                .reduce((first, second) -> second).orElseThrow();
        return mapper.readTree(ack.substring(ack.indexOf(' ') + 1));
    }

    private SimulatorTransport transport(List<String> acknowledgements) {
        return new SimulatorTransport() {
            private Consumer<String> handler;

            @Override
            public void connect() {
            }

            @Override
            public void crash() {
            }

            @Override
            public void publish(String topic, String payload, boolean retained) {
                if (topic.endsWith("/acks")) acknowledgements.add(payload);
            }

            @Override
            public void onCommand(Consumer<String> handler) {
                this.handler = handler;
            }

            @Override
            public boolean isConnected() {
                return true;
            }
        };
    }

    private static class RecordingTransport implements SimulatorTransport {
        private final List<String> messages = new ArrayList<>();
        private final List<Boolean> retained = new ArrayList<>();
        private Consumer<String> handler;

        @Override
        public void connect() {
        }

        @Override
        public void crash() {
        }

        @Override
        public void publish(String topic, String payload, boolean retained) {
            messages.add(topic + " " + payload);
            if (topic.endsWith("/status")) {
                this.retained.add(retained);
            }
        }

        @Override
        public void onCommand(Consumer<String> handler) {
            this.handler = handler;
        }

        @Override
        public boolean isConnected() {
            return true;
        }
    }

    private String command(String id, String type, Instant expiresAt) {
        return """
                {"commandId":"%s","type":"%s","slot":1,"expiresAt":"%s"}
                """.formatted(id, type, expiresAt);
    }

    private String field(String json, String name) throws Exception {
        JsonNode value = mapper.readTree(json).get(name);
        return value.asText();
    }
}
