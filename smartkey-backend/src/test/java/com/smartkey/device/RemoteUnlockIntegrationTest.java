package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.EventType;
import com.smartkey.reservation.domain.ReservationStatus;

class RemoteUnlockIntegrationTest extends DeviceTestSupport {

    private static final String REASON = "guest lost the keypad code";

    @Test
    void ownerUnlocksASlotAndTheCommandIsQueuedAndAudited() throws Exception {
        Setup setup = onlineSetup();

        unlock(setup.token(), setup.keyBoxId(), 1, REASON)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.type").value("UNLOCK"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.slotNumber").value(1));

        DeviceCommand command = latestCommand(setup);
        assertThat(command.getType()).isEqualTo(CommandType.UNLOCK);
        assertThat(command.getAccessCodeId()).isNull();
        JsonNode payload = objectMapper.readTree(command.getPayload());
        assertThat(payload.get("source").asText()).isEqualTo("OWNER");
        assertThat(payload.has("phase")).isFalse();
        assertThat(payload.get("slot").asInt()).isEqualTo(1);
        assertThat(Instant.parse(payload.get("expiresAt").asText())).isAfter(Instant.now());

        List<Map<String, Object>> audit = jdbc.queryForList(
                "select action, entity_type, entity_id, detail from owner_audit_log where action = 'REMOTE_UNLOCK_REQUESTED' "
                        + "and entity_id = ?", UUID.fromString(setup.keyBoxId()));
        assertThat(audit).hasSize(1);
        assertThat((String) audit.get(0).get("detail")).contains("slot=1").contains(command.getId().toString())
                .contains(REASON);
    }

    @Test
    void remoteUnlockDoesNotChangeTheReservationOrTheKeyState() throws Exception {
        Setup setup = onlineSetup();

        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isAccepted());

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(com.smartkey.device.domain.KeyState.UNKNOWN);
    }

    @Test
    void doorOpeningAfterARemoteUnlockIsNotUnauthorizedAndARejectedOneKeepsTheGuestCodeUsable() throws Exception {
        Setup setup = onlineSetup();
        String code = issueCode(setup);
        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isAccepted());
        DeviceCommand command = latestCommand(setup);
        jdbc.update("update device_commands set status = 'SENT', last_publish_attempt_at = now() where id = ?",
                command.getId());

        sendEvent(setup, EventType.DOOR_OPENED, 1);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.UNAUTHORIZED_DOOR_OPEN);

        sendAck(setup, command.getId(), "REJECTED");
        assertThat(reload(command).getStatus()).isEqualTo(CommandStatus.REJECTED);
        //the guest code was never used by the remote unlock
        scan(setup, code);
        assertThat(commandsOf(setup)).hasSize(2);
    }

    @Test
    void anotherOwnerGetsNotFoundAndNothingIsQueued() throws Exception {
        Setup setup = onlineSetup();
        String stranger = registerAndGetToken();

        unlock(stranger, setup.keyBoxId(), 1, REASON).andExpect(status().isNotFound());
        unlock(stranger, UUID.randomUUID().toString(), 1, REASON).andExpect(status().isNotFound());
        unlock(setup.token(), setup.keyBoxId(), 9, REASON).andExpect(status().isNotFound());

        assertThat(commandsOf(setup)).isEmpty();
        assertThat(auditCount(setup)).isZero();
    }

    @Test
    void endpointNeedsALogin() throws Exception {
        mvc.perform(post("/api/key-boxes/" + UUID.randomUUID() + "/slots/1/unlock")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reasonIsMandatoryAndLimited() throws Exception {
        Setup setup = onlineSetup();

        unlock(setup.token(), setup.keyBoxId(), 1, null).andExpect(status().isBadRequest());
        unlock(setup.token(), setup.keyBoxId(), 1, "abc").andExpect(status().isBadRequest());
        unlock(setup.token(), setup.keyBoxId(), 1, "      ").andExpect(status().isBadRequest());
        unlock(setup.token(), setup.keyBoxId(), 1, "x".repeat(201)).andExpect(status().isBadRequest());

        assertThat(commandsOf(setup)).isEmpty();
        assertThat(auditCount(setup)).isZero();
    }

    @Test
    void offlineBoxIsRefused() throws Exception {
        Setup setup = setupAroundNow();

        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isConflict());
        sendStatus(setup, "{\"online\":true,\"mode\":\"ONLINE\"}");
        sendStatus(setup, "{\"online\":false}");
        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isConflict());

        assertThat(commandsOf(setup)).isEmpty();
        assertThat(auditCount(setup)).isZero();
    }

    @Test
    void staleHeartbeatIsRefused() throws Exception {
        Setup setup = onlineSetup();
        jdbc.update("update key_boxes set last_seen_at = ? where id = ?",
                java.sql.Timestamp.from(Instant.now().minus(10, ChronoUnit.MINUTES)), UUID.fromString(setup.keyBoxId()));

        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isConflict());

        assertThat(commandsOf(setup)).isEmpty();
    }

    @Test
    void degradedModeIsRefused() throws Exception {
        Setup setup = setupAroundNow();
        sendStatus(setup, "{\"online\":true,\"mode\":\"DEGRADED\"}");

        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isConflict());

        assertThat(commandsOf(setup)).isEmpty();
    }

    @Test
    void openDoorIsRefusedButUnknownDoorIsAllowed() throws Exception {
        Setup setup = onlineSetup();
        assertThat(slotOf(setup).getDoorState()).isEqualTo(com.smartkey.device.domain.DoorState.UNKNOWN);
        sendEvent(setup, EventType.DOOR_OPENED, 1);

        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isConflict());
        assertThat(commandsOf(setup)).isEmpty();

        sendEvent(setup, EventType.DOOR_CLOSED, 1);
        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isAccepted());
    }

    @Test
    void secondUnlockWhileTheFirstIsInFlightIsRefused() throws Exception {
        Setup setup = onlineSetup();

        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isAccepted());
        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isConflict());

        assertThat(commandsOf(setup)).hasSize(1);
        assertThat(auditCount(setup)).isEqualTo(1);
        //after the command ends a new one is accepted
        jdbc.update("update device_commands set status = 'ACKED' where id = ?", latestCommand(setup).getId());
        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isAccepted());
    }

    @Test
    void sixthRequestInTheWindowIsRateLimited() throws Exception {
        Setup setup = onlineSetup();

        for (int i = 0; i < 5; i++) {
            unlock(setup.token(), setup.keyBoxId(), 1, REASON);
        }

        unlock(setup.token(), setup.keyBoxId(), 1, REASON).andExpect(status().isTooManyRequests());
        assertThat(commandsOf(setup)).hasSize(1);
    }

    private Setup onlineSetup() throws Exception {
        Setup setup = setupAroundNow();
        sendStatus(setup, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"ONLINE\"}");
        assertThat(boxOf(setup).isOnline()).isTrue();
        return setup;
    }

    private int auditCount(Setup setup) {
        return jdbc.queryForObject("select count(*) from owner_audit_log where action = 'REMOTE_UNLOCK_REQUESTED' "
                + "and entity_id = ?", Integer.class, UUID.fromString(setup.keyBoxId()));
    }

    private ResultActions unlock(String token, String boxId, int slot, String reason) throws Exception {
        String body = reason == null ? "{}" : "{\"reason\":\"" + reason + "\"}";
        return mvc.perform(post("/api/key-boxes/" + boxId + "/slots/" + slot + "/unlock")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
