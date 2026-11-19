package com.smartkey.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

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
