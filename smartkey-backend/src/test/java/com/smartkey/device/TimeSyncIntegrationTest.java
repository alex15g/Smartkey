package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.device.service.PublishFailedException;

//etapa 9 pasul 7: the backend answers every online heartbeat with its time, qos 0, never to unknown or offline boxes
class TimeSyncIntegrationTest extends DeviceTestSupport {

    private String deviceId;

    @BeforeEach
    void registerBox() throws Exception {
        deviceId = newDeviceId();
        registerBox(registerAndGetToken(), deviceId);
        clearInvocations(publisher);
    }

    @Test
    void timeIsSentWhenTheBoxConnectsWithoutAClock() throws Exception {
        long before = Instant.now().getEpochSecond();

        status(deviceId, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"DEGRADED\"}");

        long after = Instant.now().getEpochSecond();
        List<String> sent = timesSentTo(deviceId, 1);
        JsonNode time = objectMapper.readTree(sent.get(0));
        assertThat(time.get("epochSeconds").asLong()).isBetween(before, after);
        assertThat(boxRepository.findByDeviceId(deviceId).orElseThrow().isOnline()).isTrue();
    }

    @Test
    void timeHasTheDocumentedFormat() throws Exception {
        status(deviceId, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"ONLINE\",\"at\":\"" + Instant.now() + "\"}");

        JsonNode time = objectMapper.readTree(timesSentTo(deviceId, 1).get(0));
        assertThat(time.size()).isEqualTo(3);
        assertThat(time.get("type").asText()).isEqualTo("TIME");
        assertThat(UUID.fromString(time.get("commandId").asText())).isNotNull();
        //whole seconds since 1970 as a json integer, not a text and not milliseconds
        assertThat(time.get("epochSeconds").isIntegralNumber()).isTrue();
        assertThat(time.get("epochSeconds").asLong()).isBetween(Instant.now().getEpochSecond() - 60,
                Instant.now().getEpochSecond() + 1);
        assertThat(time.has("expiresAt")).isFalse();
    }

    @Test
    void timeIsSentAgainWithEveryHeartbeatWithANewId() throws Exception {
        status(deviceId, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"DEGRADED\"}");
        status(deviceId, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"ONLINE\",\"at\":\"" + Instant.now() + "\"}");
        status(deviceId, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"ONLINE\",\"at\":\"" + Instant.now() + "\"}");

        List<String> sent = timesSentTo(deviceId, 3);
        List<String> ids = sent.stream().map(json -> read(json).get("commandId").asText()).distinct().toList();
        assertThat(ids).hasSize(3);
    }

    @Test
    void timeIsNotStoredAsAnOutboxCommand() throws Exception {
        status(deviceId, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"DEGRADED\"}");

        timesSentTo(deviceId, 1);
        Integer stored = jdbc.queryForObject("select count(*) from device_commands c join key_boxes b "
                + "on b.id = c.key_box_id where b.device_id = ?", Integer.class, deviceId);
        assertThat(stored).isZero();
        verify(publisher, never()).publish(anyString(), anyString());
    }

    @Test
    void unknownBoxGetsNoTime() {
        String unknown = newDeviceId();

        status(unknown, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"DEGRADED\"}");

        verify(publisher, never()).publishAtMostOnce(anyString(), anyString());
    }

    @Test
    void lastWillOfAStoppedBoxGetsNoTime() {
        status(deviceId, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"DEGRADED\"}");
        clearInvocations(publisher);

        status(deviceId, "{\"online\":false}");

        verify(publisher, never()).publishAtMostOnce(anyString(), anyString());
        assertThat(boxRepository.findByDeviceId(deviceId).orElseThrow().isOnline()).isFalse();
    }

    @Test
    void failedSendDoesNotUndoTheHeartbeat() {
        doThrow(new PublishFailedException("mqtt client is not connected"))
                .when(publisher).publishAtMostOnce(anyString(), anyString());

        boolean routed = router.route(Topics.of(deviceId, Channel.STATUS),
                "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"DEGRADED\"}");

        assertThat(routed).isTrue();
        assertThat(boxRepository.findByDeviceId(deviceId).orElseThrow().isOnline()).isTrue();
        verify(publisher, times(1)).publishAtMostOnce(eq(Topics.commands(deviceId)), anyString());
    }

    @Test
    void eventWithTheOptionalDroppedCountIsAccepted() {
        status(deviceId, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"ONLINE\"}");
        String event = "{\"messageId\":\"" + UUID.randomUUID() + "\",\"type\":\"POWER_RESTORED\",\"occurredAt\":\""
                + Instant.now() + "\",\"detail\":null,\"late\":true,\"droppedEvents\":5}";

        boolean routed = router.route(Topics.of(deviceId, Channel.EVENTS), event);

        assertThat(routed).isTrue();
        Integer stored = jdbc.queryForObject("select count(*) from device_events e join key_boxes b "
                + "on b.id = e.key_box_id where b.device_id = ? and e.type = 'POWER_RESTORED'", Integer.class, deviceId);
        assertThat(stored).isEqualTo(1);
    }

    private void status(String device, String json) {
        router.route(Topics.of(device, Channel.STATUS), json);
    }

    private List<String> timesSentTo(String device, int count) {
        ArgumentCaptor<String> payloads = ArgumentCaptor.forClass(String.class);
        verify(publisher, times(count)).publishAtMostOnce(eq(Topics.commands(device)), payloads.capture());
        return payloads.getAllValues();
    }

    private JsonNode read(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
