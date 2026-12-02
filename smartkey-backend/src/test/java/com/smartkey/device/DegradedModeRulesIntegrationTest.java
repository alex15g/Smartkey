package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DoorState;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBoxMode;

//CT13, the rules of the degraded mode checked over a real broker with a box that sends hand made messages
class DegradedModeRulesIntegrationTest extends DegradedBrokerTestSupport {

    @Test
    void degradedModeAcceptsADoorOpenedByTheBoxAndRefusesAnOwnerUnlock() throws Exception {
        Setup setup = newSetup();
        BoxLine line = new BoxLine(setup.deviceId());
        line.status("{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"ONLINE\"}");
        eventually(() -> assertThat(boxOf(setup).isOnline()).isTrue());

        line.modeChanged("DEGRADED");
        eventually(() -> assertThat(boxOf(setup).getMode()).isEqualTo(KeyBoxMode.DEGRADED));

        //the box decides alone in this mode, so the opening is not judged by unlock commands right away,
        //it waits for an offline code report of the same slot
        line.event(EventType.DOOR_OPENED, 1);
        eventually(() -> assertThat(slotDoor(setup)).isEqualTo(DoorState.OPEN));
        awaitHandled(line, setup);
        assertThat(countEvents(setup, EventType.UNAUTHORIZED_DOOR_OPEN)).isZero();
        line.event(EventType.DOOR_CLOSED, 1);
        eventually(() -> assertThat(slotDoor(setup)).isEqualTo(DoorState.CLOSED));

        //the owner can not unlock remotely while the box works on its own
        remoteUnlock(setup).andExpect(status().isConflict());
        assertThat(commandRepository.findByKeyBoxIdOrderByCreatedAtDesc(UUID.fromString(setup.keyBoxId()),
                org.springframework.data.domain.PageRequest.of(0, 20))).isEmpty();

        //back online no code report came for that opening, so the owner gets the offline alert now
        line.modeChanged("ONLINE");
        eventually(() -> assertThat(boxOf(setup).getMode()).isEqualTo(KeyBoxMode.ONLINE));
        eventually(() -> assertThat(countEvents(setup, EventType.UNAUTHORIZED_DOOR_OPEN)).isEqualTo(1));
        assertThat(jdbc.queryForObject("select detail from device_events where key_box_id = ? "
                + "and type = 'UNAUTHORIZED_DOOR_OPEN'", String.class, UUID.fromString(setup.keyBoxId())))
                .isEqualTo("OFFLINE");

        //in normal mode the same door event is suspicious right away and the remote unlock works
        line.event(EventType.DOOR_OPENED, 1);
        eventually(() -> assertThat(countEvents(setup, EventType.UNAUTHORIZED_DOOR_OPEN)).isEqualTo(2));
        line.event(EventType.DOOR_CLOSED, 1);
        eventually(() -> assertThat(slotDoor(setup)).isEqualTo(DoorState.CLOSED));
        line.status("{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"ONLINE\"}");
        remoteUnlock(setup).andExpect(status().isAccepted());
        eventually(() -> assertThat(line.commands()).anyMatch(command -> command.contains("\"UNLOCK\"") && command.contains("OWNER")));
    }

    @Test
    void theClockToleranceOfFiveMinutesDecidesTheWindowFlag() throws Exception {
        Setup setup = newSetup();
        BoxLine line = new BoxLine(setup.deviceId());
        String inside = readField(createCode(setup, "{\"validDays\":1}").andExpect(status().isCreated()).andReturn(), "id");
        String outside = readField(createCode(setup, "{\"validDays\":1}").andExpect(status().isCreated()).andReturn(), "id");
        Instant validUntil = ((java.sql.Timestamp) codeRow(inside).get("valid_until")).toInstant();

        //the box clock may run a few minutes late or early, a use just after the end still counts as inside
        line.offlineUse(inside, 1, "GRANTED", validUntil.plus(4, ChronoUnit.MINUTES));
        line.offlineUse(outside, 1, "GRANTED", ((java.sql.Timestamp) codeRow(outside).get("valid_until")).toInstant()
                .plus(6, ChronoUnit.MINUTES));
        eventually(() -> assertThat(auditDetails(setup, "BACKUP_CODE_USED")).hasSize(2));

        assertThat(codeRow(inside).get("used_at")).isNotNull();
        assertThat(codeRow(outside).get("needs_review")).isEqualTo(true);
        assertThat(auditDetails(setup, "BACKUP_CODE_USED")).anySatisfy(detail -> assertThat(detail).contains("inWindow=true"));
        assertThat(auditDetails(setup, "BACKUP_CODE_USED")).anySatisfy(detail -> assertThat(detail).contains("inWindow=false"));
        eventually(() -> assertThat(notificationCount(setup, "DEVICE_BACKUP_CODE_USED")).isEqualTo(2));
    }

    @Test
    void aCodeUsedAfterItsRevocationIsKeptAndFlaggedForReview() throws Exception {
        Setup setup = newSetup();
        BoxLine line = new BoxLine(setup.deviceId());
        String codeId = readField(createCode(setup, "{}").andExpect(status().isCreated()).andReturn(), "id");
        mvc.perform(delete("/api/key-boxes/" + setup.keyBoxId() + "/backup-codes/" + codeId)
                .header("Authorization", "Bearer " + setup.token())).andExpect(status().isNoContent());
        listCodes(setup).andExpect(status().isOk());

        //the box did not get the revocation yet, so it opened with the code and reports it later
        line.offlineUse(codeId, 1, "GRANTED", Instant.now());

        eventually(() -> assertThat(codeRow(codeId).get("used_at")).isNotNull());
        assertThat(codeRow(codeId).get("needs_review")).isEqualTo(true);
        assertThat(codeRow(codeId).get("revoked_at")).isNotNull();
        assertThat(auditDetails(setup, "BACKUP_CODE_USED")).hasSize(1).allSatisfy(detail ->
                assertThat(detail).contains("afterRevocation=true"));
        assertThat(notificationCount(setup, "DEVICE_BACKUP_CODE_USED")).isEqualTo(1);
    }

    @Test
    void reportsThatDoNotMatchACodeOfThisBoxAreRefusedAndChangeNothing() throws Exception {
        Setup setup = newSetup();
        Setup other = newSetup();
        BoxLine line = new BoxLine(setup.deviceId());
        String ownCode = readField(createCode(setup, "{}").andExpect(status().isCreated()).andReturn(), "id");
        String foreignCode = readField(createCode(other, "{}").andExpect(status().isCreated()).andReturn(), "id");
        long version = boxOf(setup).getCodesVersion();

        line.offlineUse(UUID.randomUUID().toString(), 1, "GRANTED", Instant.now());
        line.offlineUse(foreignCode, 1, "GRANTED", Instant.now());
        line.offlineUse(null, 1, "GRANTED", Instant.now());
        line.offlineUse(ownCode, 1, "REJECTED", Instant.now());
        line.offlineUse(ownCode, 2, "GRANTED", Instant.now());

        eventually(() -> assertThat(countEvents(setup, EventType.DEVICE_MESSAGE_REJECTED)).isEqualTo(5));
        assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isZero();
        assertThat(codeRow(ownCode).get("used_at")).isNull();
        assertThat(codeRow(foreignCode).get("used_at")).isNull();
        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(version);
        assertThat(jdbc.queryForObject("select count(*) from access_attempts where source = 'OFFLINE' and offline_code_id in (?, ?)",
                Integer.class, UUID.fromString(ownCode), UUID.fromString(foreignCode))).isZero();
    }

    @Test
    void aRejectedListStaysUnconfirmedAndTheNextHeartbeatSendsItAgain() throws Exception {
        Setup setup = newSetup();
        BoxLine line = new BoxLine(setup.deviceId());
        line.status("{\"online\":true,\"mode\":\"ONLINE\"}");
        eventually(() -> assertThat(boxOf(setup).isOnline()).isTrue());
        createCode(setup, "{}").andExpect(status().isCreated());
        eventually(() -> assertThat(line.commands()).hasSize(1));
        DeviceCommand first = syncsOf(setup).get(0);

        //a box that can not store the list refuses it, the old list stays on the box and the backend keeps it dirty
        line.ack(first.getId(), "REJECTED");
        eventually(() -> assertThat(commandRepository.findById(first.getId()).orElseThrow().getStatus())
                .isEqualTo(CommandStatus.REJECTED));
        assertThat(boxOf(setup).getSyncedCodesVersion()).isZero();
        assertThat(commandRepository.findById(first.getId()).orElseThrow().getPayload()).contains("\"redacted\":true");

        line.status("{\"online\":true,\"mode\":\"ONLINE\"}");
        eventually(() -> assertThat(syncsOf(setup)).hasSize(2));
        assertThat(line.commands()).hasSize(2);

        //the box confirms the second try, the synced version moves and nothing more is queued
        line.ack(syncsOf(setup).get(0).getId(), "OK");
        eventually(() -> assertThat(boxOf(setup).getSyncedCodesVersion()).isEqualTo(1));
        line.status("{\"online\":true,\"mode\":\"ONLINE\"}");
        awaitHandled(line, setup);
        assertThat(syncsOf(setup)).hasSize(2);
        assertThat(deadLetters(setup)).isZero();
    }

    @Test
    void anUnreadableReportIsAcknowledgedAndTheNextMessageStillGetsThrough() throws Exception {
        Setup setup = newSetup();
        BoxLine line = new BoxLine(setup.deviceId());

        //the unreadable report is acknowledged and dropped, a stuck message would block everything behind it
        line.publishRaw("events", "{\"messageId\":\"" + UUID.randomUUID() + "\",\"type\":\"OFFLINE_CODE_USED\","
                + "\"occurredAt\":\"not-a-time\",\"codeRef\":\"x\"}");
        awaitHandled(line, setup);

        assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isZero();
        assertThat(countEvents(setup, EventType.POWER_RESTORED)).isEqualTo(1);
    }

    private org.springframework.test.web.servlet.ResultActions remoteUnlock(Setup setup) throws Exception {
        return mvc.perform(post("/api/key-boxes/" + setup.keyBoxId() + "/slots/1/unlock")
                .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"guest is locked out\"}"));
    }

    private DoorState slotDoor(Setup setup) {
        String state = jdbc.queryForObject("select door_state from slots where key_box_id = ? and slot_number = 1",
                String.class, UUID.fromString(setup.keyBoxId()));
        return DoorState.valueOf(state);
    }
}
