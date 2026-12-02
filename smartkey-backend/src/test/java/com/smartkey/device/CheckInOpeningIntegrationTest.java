package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.domain.DoorState;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyState;
import com.smartkey.device.domain.OpeningKind;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.reservation.domain.ReservationStatus;

//a guest is checked in when one opening shows the key removed and the door closed afterwards
//only a guest pin, an owner unlock and a backup code start such an opening, a staff card does not
class CheckInOpeningIntegrationTest extends DeviceTestSupport {

    //after the scans of the test, a scan is a slot event too and older events would be stale
    private final Instant base = Instant.now().plus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

    @Test
    void arrivalPinOpeningWithKeyRemovedAndDoorClosedChecksIn() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));

        openRemoveClose(setup);

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(slotOf(setup).getOpeningKind()).isNull();
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.KEY_STATE_CONFLICT, EventType.UNAUTHORIZED_DOOR_OPEN);
    }

    @Test
    void remoteOpeningByTheOwnerWithKeyRemovedAndDoorClosedChecksIn() throws Exception {
        Setup setup = setupAroundNow();
        sendStatus(setup, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"ONLINE\"}");
        mvc.perform(post("/api/key-boxes/" + setup.keyBoxId() + "/slots/1/unlock")
                        .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"guest lost the keypad code\"}"))
                .andExpect(status().isAccepted());
        assertThat(slotOf(setup).getOpeningKind()).isEqualTo(OpeningKind.OWNER);

        openRemoveClose(setup);

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.UNAUTHORIZED_DOOR_OPEN);
        //the database is shared between tests, an online box without heartbeats would be picked up by the watchdog tests
        jdbc.update("update key_boxes set online = false where id = ?", UUID.fromString(setup.keyBoxId()));
    }

    @Test
    void backupCodeOpeningWithKeyRemovedAndDoorClosedChecksIn() throws Exception {
        Setup setup = setupAroundNow();
        String codeId = createBackupCode(setup);
        Instant start = Instant.now().minus(30, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

        offlineEvent(setup, "MODE_CHANGED", start, "DEGRADED", null);
        offlineEvent(setup, "OFFLINE_CODE_USED", start.plusSeconds(10), null, codeId);
        assertThat(slotOf(setup).getOpeningKind()).isEqualTo(OpeningKind.OFFLINE_CODE);
        sendEvent(setup, EventType.DOOR_OPENED, 1, start.plusSeconds(20));
        sendEvent(setup, EventType.KEY_REMOVED, 1, start.plusSeconds(30));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        sendEvent(setup, EventType.DOOR_CLOSED, 1, start.plusSeconds(40));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.UNAUTHORIZED_DOOR_OPEN);
    }

    @Test
    void staffCardOpeningNeverChecksTheGuestIn() throws Exception {
        Setup setup = setupAroundNow();
        String uid = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        registerCard(setup, uid);
        tap(setup, uid);
        assertThat(slotOf(setup).getOpeningKind()).isEqualTo(OpeningKind.STAFF_CARD);

        openRemoveClose(setup);

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        //the staff member took the key, the box knows it
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.KEY_STATE_CONFLICT, EventType.UNAUTHORIZED_DOOR_OPEN);
    }

    @Test
    void keyRemovedWhileTheDoorStaysOpenWaitsForTheDoorToClose() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);

        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(3));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
    }

    @Test
    void doorClosedProcessedBeforeTheKeyRemovedStillChecksIn() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(3));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        //stamped before the door close, it reaches the server after it
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.KEY_STATE_CONFLICT);
    }

    @Test
    void keyRemovedAfterTheDoorWasClosedIsStillAConflict() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(2));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(3));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(eventTypesOf(setup)).containsOnlyOnce(EventType.KEY_STATE_CONFLICT);
    }

    @Test
    void doorOpenedAgainBeforeTheKeyWaitsForTheLastClose() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(2));
        sendEvent(setup, EventType.DOOR_OPENED, 1, at(3));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(4));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);

        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(5));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
    }

    @Test
    void keyRemovedAndDoorClosedWithoutAnyOpeningDoNotCheckIn() throws Exception {
        Setup setup = setupAroundNow();

        sendEvent(setup, EventType.KEY_REMOVED, 1, at(1));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(2));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
    }

    @Test
    void aForcedDoorLongAfterAnUnusedUnlockDoesNotCheckIn() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        //the unlock was sent hours ago and nobody opened the door then
        jdbc.update("update device_commands set last_publish_attempt_at = ? where key_box_id = ?",
                java.sql.Timestamp.from(Instant.now().minus(5, ChronoUnit.HOURS)), UUID.fromString(setup.keyBoxId()));

        openRemoveClose(setup);

        assertThat(eventTypesOf(setup)).contains(EventType.UNAUTHORIZED_DOOR_OPEN);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(slotOf(setup).getOpeningKind()).isNull();
    }

    @Test
    void eventsAfterTheStayIsCheckedInChangeNothing() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        openRemoveClose(setup);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        long version = reservationOf(setup).getVersion();

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(10));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(11));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(12));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(reservationOf(setup).getVersion()).isEqualTo(version);
    }

    private void openRemoveClose(Setup setup) {
        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(3));
    }

    private Instant at(int seconds) {
        return base.plusSeconds(seconds);
    }

    private void registerCard(Setup setup, String uid) throws Exception {
        mvc.perform(post("/api/staff-cards").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"Maria\",\"uid\":\"" + uid + "\",\"cabinIds\":[\"" + setup.cabinId() + "\"]}"))
                .andExpect(status().isCreated());
    }

    private void tap(Setup setup, String uid) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        node.put("type", "RFID");
        node.put("slot", 1);
        node.put("uid", uid);
        node.put("scannedAt", Instant.now().toString());
        router.route(Topics.of(setup.deviceId(), Channel.SCAN), node.toString());
    }

    private String createBackupCode(Setup setup) throws Exception {
        var created = mvc.perform(post("/api/key-boxes/" + setup.keyBoxId() + "/slots/1/backup-codes")
                        .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated()).andReturn();
        return readField(created, "id");
    }

    //messages as the firmware sends them after a reconnect: a mode change and the report of the backup code
    private void offlineEvent(Setup setup, String type, Instant at, String mode, String codeId) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        node.put("type", type);
        node.put("occurredAt", at.toString());
        node.put("late", true);
        if (mode != null) {
            node.put("detail", mode);
            node.put("previousMode", "ONLINE");
        } else {
            node.put("slot", 1);
            node.put("codeRef", codeId);
            node.put("outcome", "GRANTED");
            node.put("syncVersion", 1);
        }
        assertThat(router.route(Topics.of(setup.deviceId(), Channel.EVENTS), node.toString())).isTrue();
    }
}
