package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.smartkey.access.domain.AccessPhase;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBoxMode;
import com.smartkey.device.protocol.AckMessage;
import com.smartkey.device.protocol.AckStatus;
import com.smartkey.device.protocol.CommandMessage;
import com.smartkey.device.protocol.EventMessage;
import com.smartkey.device.protocol.ScanMessage;
import com.smartkey.device.protocol.StatusMessage;

//same settings as the mapper of spring boot
class ProtocolJsonTest {

    private final ObjectMapper mapper = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @Test
    void readsAScan() throws Exception {
        UUID id = UUID.randomUUID();
        ScanMessage scan = mapper.readValue(
                "{\"messageId\":\"" + id + "\",\"slot\":2,\"code\":\"123456\",\"scannedAt\":\"2026-11-12T10:00:00Z\"}",
                ScanMessage.class);

        assertThat(scan.messageId()).isEqualTo(id);
        assertThat(scan.slot()).isEqualTo(2);
        assertThat(scan.code()).isEqualTo("123456");
        assertThat(scan.scannedAt()).isEqualTo(Instant.parse("2026-11-12T10:00:00Z"));
    }

    @Test
    void scanWithoutMessageIdIsRefused() {
        assertThatThrownBy(() -> mapper.readValue("{\"slot\":1,\"code\":\"123456\"}", ScanMessage.class))
                .hasMessageContaining("messageId");
    }

    @Test
    void readsAnAckAndIgnoresUnknownFields() throws Exception {
        UUID message = UUID.randomUUID();
        UUID command = UUID.randomUUID();
        AckMessage ack = mapper.readValue("{\"messageId\":\"" + message + "\",\"commandId\":\"" + command
                + "\",\"status\":\"REJECTED\",\"reason\":\"expired\",\"future\":1}", AckMessage.class);

        assertThat(ack.commandId()).isEqualTo(command);
        assertThat(ack.status()).isEqualTo(AckStatus.REJECTED);
        assertThat(ack.reason()).isEqualTo("expired");
    }

    @Test
    void readsAnEventOfTheWholeBoxWithoutSlot() throws Exception {
        EventMessage event = mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"TAMPER\",\"detail\":\"opened\"}", EventMessage.class);

        assertThat(event.type()).isEqualTo(EventType.TAMPER);
        assertThat(event.slot()).isNull();
    }

    @Test
    void unknownEventTypeIsRefused() {
        assertThatThrownBy(() -> mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"EXPLODED\"}", EventMessage.class)).isInstanceOf(Exception.class);
    }

    @Test
    void lastWillIsAnOfflineStatus() throws Exception {
        StatusMessage status = mapper.readValue("{\"online\":false}", StatusMessage.class);

        assertThat(status.online()).isFalse();
        assertThat(status.mode()).isNull();
    }

    @Test
    void readsAHeartbeat() throws Exception {
        StatusMessage status = mapper.readValue(
                "{\"online\":true,\"firmware\":\"1.2.0\",\"mode\":\"DEGRADED\"}", StatusMessage.class);

        assertThat(status.online()).isTrue();
        assertThat(status.firmware()).isEqualTo("1.2.0");
        assertThat(status.mode()).isEqualTo(KeyBoxMode.DEGRADED);
    }

    @Test
    void unlockCommandHasNoReason() throws Exception {
        Instant now = Instant.parse("2026-11-12T10:00:00Z");
        CommandMessage unlock = CommandMessage.unlock(UUID.randomUUID(), 1, AccessPhase.ARRIVAL, now, now.plusSeconds(30));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(unlock));

        assertThat(json.get("type").asText()).isEqualTo("UNLOCK");
        assertThat(json.get("phase").asText()).isEqualTo("ARRIVAL");
        assertThat(json.get("expiresAt").asText()).isEqualTo("2026-11-12T10:00:30Z");
        assertThat(json.has("reason")).isFalse();
    }

    @Test
    void denyCommandHasReasonAndNoPhase() throws Exception {
        Instant now = Instant.parse("2026-11-12T10:00:00Z");
        CommandMessage deny = CommandMessage.deny(UUID.randomUUID(), 2, "LOCKED_OUT", now, now.plusSeconds(30));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(deny));

        assertThat(json.get("type").asText()).isEqualTo("DENY");
        assertThat(json.get("reason").asText()).isEqualTo("LOCKED_OUT");
        assertThat(json.has("phase")).isFalse();
    }
}
