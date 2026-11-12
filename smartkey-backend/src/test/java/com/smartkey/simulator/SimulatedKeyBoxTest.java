package com.smartkey.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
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
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null), transport);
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
    void expiredCommandIsRejectedAndNeverExecuted() throws Exception {
        List<String> acknowledgements = new ArrayList<>();
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", "box-1", 2, null, null),
                transport(acknowledgements));

        box.onCommand(command("command-2", "UNLOCK", Instant.now()));

        assertThat(field(acknowledgements.get(0), "status")).isEqualTo("REJECTED");
        assertThat(field(acknowledgements.get(0), "reason")).isEqualTo("expired");
        assertThat(box.describe()).contains("unlockedSlots=[]");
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
