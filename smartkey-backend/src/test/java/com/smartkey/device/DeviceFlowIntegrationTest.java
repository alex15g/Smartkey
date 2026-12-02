package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.sql.Timestamp;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DoorState;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBoxMode;
import com.smartkey.device.domain.KeyState;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.device.service.CommandDispatcher;
import com.smartkey.device.service.PublishFailedException;
import com.smartkey.reservation.domain.ReservationStatus;

class DeviceFlowIntegrationTest extends DeviceTestSupport {

    @Autowired
    private CommandDispatcher dispatcher;

    @Test
    void arrivalFromScanToCheckIn() throws Exception {
        Setup setup = setupAroundNow();
        String code = issueCode(setup);

        scan(setup, code);

        DeviceCommand unlock = latestCommand(setup);
        assertThat(unlock.getType()).isEqualTo(CommandType.UNLOCK);
        assertThat(unlock.getStatus()).isEqualTo(CommandStatus.SENT);
        assertThat(unlock.getAttempts()).isEqualTo(1);
        assertThat(unlock.getPayload()).contains("\"phase\":\"ARRIVAL\"").contains(unlock.getId().toString());
        verify(publisher).publish(eq(Topics.commands(setup.deviceId())), eq(unlock.getPayload()));

        sendAck(setup, unlock.getId(), "OK");
        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.ACKED);

        sendEvent(setup, EventType.DOOR_OPENED, 1);
        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.OPEN);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.UNAUTHORIZED_DOOR_OPEN);

        //the key alone does not start the stay, the door must close too
        sendEvent(setup, EventType.KEY_REMOVED, 1);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);

        sendEvent(setup, EventType.DOOR_CLOSED, 1);
        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);

        mvc.perform(get("/api/key-boxes/" + setup.keyBoxId() + "/events").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].type", hasItem("KEY_REMOVED")));
        mvc.perform(get("/api/key-boxes/" + setup.keyBoxId() + "/commands").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("ACKED"));
    }

    @Test
    void arrivalCodeIsDeniedAfterPhysicalCheckIn() throws Exception {
        Setup setup = setupAroundNow();
        String arrivalCode = issueCode(setup);
        checkInWithArrivalPin(setup, arrivalCode, Instant.now().plusSeconds(60));

        scan(setup, arrivalCode);

        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.DENY);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
    }

    @Test
    void departureEndsTheStayWhenTheKeyIsBack() throws Exception {
        Setup setup = setupStay(Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().plus(3, ChronoUnit.HOURS));
        String[] codes = issueBothCodes(setup);
        checkInWithArrivalPin(setup, codes[0], Instant.now().plusSeconds(60));

        scan(setup, codes[1]);

        DeviceCommand unlock = latestCommand(setup);
        assertThat(unlock.getType()).isEqualTo(CommandType.UNLOCK);
        assertThat(unlock.getPayload()).contains("\"phase\":\"DEPARTURE\"");

        Instant later = Instant.now().plusSeconds(90);
        sendEvent(setup, EventType.DOOR_OPENED, 1, later);
        sendEvent(setup, EventType.KEY_RETURNED, 1, later.plusSeconds(1));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        sendEvent(setup, EventType.DOOR_CLOSED, 1, later.plusSeconds(2));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.IN_BOX);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
    }

    @Test
    void wrongCodeGetsADenyAndNoUnlock() throws Exception {
        Setup setup = setupAroundNow();
        String code = issueCode(setup);

        scan(setup, code.equals("000000") ? "000001" : "000000");

        DeviceCommand deny = latestCommand(setup);
        assertThat(deny.getType()).isEqualTo(CommandType.DENY);
        assertThat(deny.getPayload()).contains("\"reason\":\"DENIED\"");
        assertThat(commandsOf(setup)).noneMatch(command -> command.getType() == CommandType.UNLOCK);
        assertThat(eventTypesOf(setup)).contains(EventType.SCAN_REJECTED);

        //the good code still works, a wrong try does not burn it
        scan(setup, code);
        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.UNLOCK);
    }

    @Test
    void unknownSlotGetsADeny() throws Exception {
        Setup setup = setupAroundNow();

        router.route(Topics.of(setup.deviceId(), Channel.SCAN), scanJson(7, "123456"));

        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.DENY);
        assertThat(eventTypesOf(setup)).contains(EventType.SCAN_REJECTED);
    }

    @Test
    void sameScanDeliveredTwiceCreatesOneCommand() throws Exception {
        Setup setup = setupAroundNow();
        String code = issueCode(setup);
        String message = scanJson(1, code);
        String topic = Topics.of(setup.deviceId(), Channel.SCAN);

        router.route(topic, message);
        router.route(topic, message);

        assertThat(commandsOf(setup)).hasSize(1);
        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.UNLOCK);
    }

    @Test
    void sameEventDeliveredTwiceIsAppliedOnce() throws Exception {
        Setup setup = setupAroundNow();
        String message = "{\"messageId\":\"" + UUID.randomUUID() + "\",\"type\":\"TAMPER\",\"detail\":\"opened\"}";
        String topic = Topics.of(setup.deviceId(), Channel.EVENTS);

        router.route(topic, message);
        router.route(topic, message);

        assertThat(eventTypesOf(setup)).containsOnlyOnce(EventType.TAMPER);
    }

    @Test
    void eventHistoryPersistsOnlyDocumentedSafeDetails() throws Exception {
        Setup setup = setupAroundNow();
        sendDetailedEvent(setup, EventType.TAMPER, "pin=123456");
        sendDetailedEvent(setup, EventType.POWER_LOST, "mqtt-password=hidden");
        sendDetailedEvent(setup, EventType.TAMPER, "arbitrary device supplied text");
        sendDetailedEvent(setup, EventType.MODE_CHANGED, "credential=hidden");
        sendDetailedEvent(setup, EventType.MODE_CHANGED, "DEGRADED");

        UUID keyBoxId = UUID.fromString(setup.keyBoxId());
        assertThat(jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and detail is not null "
                + "and not (type = 'MODE_CHANGED' and detail in ('ONLINE', 'DEGRADED'))", Integer.class, keyBoxId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from device_events where key_box_id = ? "
                + "and type = 'MODE_CHANGED' and detail = 'DEGRADED'", Integer.class, keyBoxId)).isEqualTo(1);

        MvcResult history = mvc.perform(get("/api/key-boxes/" + setup.keyBoxId() + "/events")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].type", hasItem("TAMPER")))
                .andExpect(jsonPath("$[*].type", hasItem("POWER_LOST")))
                .andExpect(jsonPath("$[*].detail", hasItem("DEGRADED"))).andReturn();
        String response = history.getResponse().getContentAsString();
        assertThat(response).doesNotContain("123456", "mqtt-password", "arbitrary device supplied text", "credential=hidden");
    }

    private void sendDetailedEvent(Setup setup, EventType type, String detail) {
        var message = objectMapper.createObjectNode();
        message.put("messageId", UUID.randomUUID().toString());
        message.put("type", type.name());
        message.put("detail", detail);
        message.put("occurredAt", Instant.now().toString());
        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), message.toString());
    }

    @Test
    void doorOpenedWithoutUnlockRaisesAnAlertEvent() throws Exception {
        Setup setup = setupAroundNow();

        sendEvent(setup, EventType.DOOR_OPENED, 1);

        assertThat(eventTypesOf(setup)).contains(EventType.DOOR_OPENED, EventType.UNAUTHORIZED_DOOR_OPEN);
    }

    @Test
    void doorOpenedInDegradedModeIsNotSuspicious() throws Exception {
        Setup setup = setupAroundNow();
        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), "{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"MODE_CHANGED\",\"detail\":\"DEGRADED\"}");
        assertThat(boxOf(setup).getMode()).isEqualTo(KeyBoxMode.DEGRADED);

        sendEvent(setup, EventType.DOOR_OPENED, 1);

        assertThat(eventTypesOf(setup)).doesNotContain(EventType.UNAUTHORIZED_DOOR_OPEN);
    }

    @Test
    void keyRemovedWithoutAStayChangesOnlyTheSlot() throws Exception {
        Setup setup = setupStay(Instant.now().plus(5, ChronoUnit.DAYS), Instant.now().plus(7, ChronoUnit.DAYS));

        sendEvent(setup, EventType.KEY_REMOVED, 1);

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void keyReturnedWithoutKeyWithGuestIsRetainedButDoesNotChangeState() throws Exception {
        Setup setup = setupAroundNow();

        sendEvent(setup, EventType.KEY_RETURNED, 1);

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.UNKNOWN);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(eventTypesOf(setup)).contains(EventType.KEY_RETURNED);
    }

    @Test
    void lateKeyReturnIsRetainedButDoesNotUndoTheNewerKeyRemoval() throws Exception {
        Setup setup = setupAroundNow();
        Instant removalAt = Instant.now();
        sendEvent(setup, EventType.KEY_REMOVED, 1, removalAt);

        sendEvent(setup, EventType.KEY_RETURNED, 1, removalAt.minusSeconds(1));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        //no opening started this removal, so the stay is not checked in
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(eventTypesOf(setup)).contains(EventType.KEY_REMOVED, EventType.KEY_RETURNED);
    }

    @Test
    void uncertainPublishResultIsRetriedAfterTheAckTimeout() throws Exception {
        Setup setup = setupAroundNow();
        String code = issueCode(setup);
        doThrow(new PublishFailedException("broker down")).when(publisher).publish(anyString(), anyString());

        scan(setup, code);

        DeviceCommand command = latestCommand(setup);
        assertThat(command.getStatus()).isEqualTo(CommandStatus.SENT);
        assertThat(command.getAttempts()).isEqualTo(1);

        doNothing().when(publisher).publish(anyString(), anyString());
        jdbc.update("update device_commands set last_publish_attempt_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(20)), command.getId());
        dispatcher.requeueUnacked();
        dispatcher.dispatchPending();

        assertThat(reload(command).getStatus()).isEqualTo(CommandStatus.SENT);
        assertThat(reload(command).getAttempts()).isEqualTo(2);
    }

    @Test
    void ackIsFinalAndRepeatedAcksChangeNothing() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        DeviceCommand unlock = latestCommand(setup);

        sendAck(setup, unlock.getId(), "OK");
        sendAck(setup, unlock.getId(), "REJECTED");

        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.ACKED);
    }

    @Test
    void rejectedAckIsKept() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        DeviceCommand unlock = latestCommand(setup);

        sendAck(setup, unlock.getId(), "REJECTED");

        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.REJECTED);
    }

    @Test
    void heartbeatAndLastWillMoveTheBoxOnlineAndOffline() throws Exception {
        Setup setup = setupAroundNow();

        sendStatus(setup, "{\"online\":true,\"firmware\":\"1.2.0\",\"mode\":\"ONLINE\"}");
        assertThat(boxOf(setup).isOnline()).isTrue();
        assertThat(boxOf(setup).getFirmwareVersion()).isEqualTo("1.2.0");
        assertThat(eventTypesOf(setup)).contains(EventType.DEVICE_ONLINE);

        sendStatus(setup, "{\"online\":false}");
        assertThat(boxOf(setup).isOnline()).isFalse();
        assertThat(eventTypesOf(setup)).contains(EventType.DEVICE_OFFLINE);
    }

    @Test
    void badMessagesAreIgnoredWithoutAnError() throws Exception {
        Setup setup = setupAroundNow();

        router.route(Topics.of(setup.deviceId(), Channel.SCAN), "this is not json");
        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), "{\"type\":\"TAMPER\"}");
        router.route("smartkey/devices/" + setup.deviceId() + "/nonsense", "{}");
        router.route(Topics.of("box-that-does-not-exist", Channel.SCAN), scanJson(1, "123456"));

        assertThat(commandsOf(setup)).isEmpty();
        verify(publisher, never()).publish(eq(Topics.commands("box-that-does-not-exist")), anyString());
    }

    @Test
    void nullAndEmptyPayloadsAreIgnoredOnEveryChannel() throws Exception {
        Setup setup = setupAroundNow();

        for (Channel channel : List.of(Channel.SCAN, Channel.ACKS, Channel.EVENTS, Channel.STATUS)) {
            router.route(Topics.of(setup.deviceId(), channel), "null");
            router.route(Topics.of(setup.deviceId(), channel), "");
        }

        assertThat(commandsOf(setup)).isEmpty();
        assertThat(eventTypesOf(setup)).isEmpty();
    }

    @Test
    void unknownEventTypeIsIgnoredAndNothingIsRecorded() throws Exception {
        Setup setup = setupAroundNow();
        UUID messageId = UUID.randomUUID();

        router.route(Topics.of(setup.deviceId(), Channel.EVENTS),
                "{\"messageId\":\"" + messageId + "\",\"type\":\"SELF_DESTRUCT\",\"slot\":1}");

        assertThat(eventTypesOf(setup)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from processed_messages where message_id = ?",
                Integer.class, messageId)).isZero();
    }

    @Test
    void validEventAfterAnInvalidOneIsStillApplied() throws Exception {
        Setup setup = setupAroundNow();
        String topic = Topics.of(setup.deviceId(), Channel.EVENTS);

        router.route(topic, "{\"messageId\":\"not-a-uuid\",\"type\":\"TAMPER\"}");
        router.route(topic, "null");
        router.route(topic, "{\"messageId\":\"" + UUID.randomUUID() + "\",\"type\":\"TAMPER\",\"detail\":\"opened\"}");

        assertThat(eventTypesOf(setup)).containsOnlyOnce(EventType.TAMPER);
    }
}
