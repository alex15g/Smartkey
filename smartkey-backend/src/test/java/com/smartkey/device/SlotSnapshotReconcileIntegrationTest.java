package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.domain.DoorState;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyState;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.reservation.domain.ReservationStatus;

//fn-22: the sensor snapshot in the status at connect corrects the slot, never the reservation
class SlotSnapshotReconcileIntegrationTest extends DeviceTestSupport {

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    @Test
    void unknownStateIsLearnedWithoutAnAlert() throws Exception {
        Setup setup = setupAroundNow();

        sendSnapshot(setup, now, slot(1, false, true));

        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.IN_BOX);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.SLOT_STATE_RECONCILED);
        assertThat(boxOf(setup).isOnline()).isTrue();
    }

    @Test
    void matchingSnapshotChangesNothing() throws Exception {
        Setup setup = checkedInStay();
        long version = reservationOf(setup).getVersion();

        sendSnapshot(setup, now, slot(1, false, false));

        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(reservationOf(setup).getVersion()).isEqualTo(version);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.SLOT_STATE_RECONCILED);
    }

    @Test
    void discrepancyCorrectsTheSlotAlertsTheOwnerOnceAndKeepsTheReservation() throws Exception {
        Setup setup = checkedInStay();
        long version = reservationOf(setup).getVersion();

        //the key went back while the box was away and the event was lost
        sendSnapshot(setup, now, slot(1, true, true));

        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.OPEN);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.IN_BOX);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(reservationOf(setup).getVersion()).isEqualTo(version);
        assertThat(eventTypesOf(setup)).containsOnlyOnce(EventType.SLOT_STATE_RECONCILED);
        assertThat(eventRepository.findFirstByKeyBoxIdAndSlotNumberAndTypeInOrderByOccurredAtDesc(
                UUID.fromString(setup.keyBoxId()), 1, java.util.Set.of(EventType.SLOT_STATE_RECONCILED))
                .orElseThrow().getOccurredAt()).isEqualTo(now);
        assertThat(notificationsOf(setup, "DEVICE_SLOT_STATE_RECONCILED")).isEqualTo(1);
    }

    @Test
    void retainedSnapshotFromLongAgoOrFromTheFutureChangesNothing() throws Exception {
        Setup setup = checkedInStay();

        sendSnapshot(setup, now.minus(10, ChronoUnit.MINUTES), slot(1, true, true));
        sendSnapshot(setup, now.plus(10, ChronoUnit.MINUTES), slot(1, true, true));

        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.SLOT_STATE_RECONCILED);
    }

    @Test
    void snapshotWithoutTimestampIsIgnoredButTheHeartbeatStillCounts() throws Exception {
        Setup setup = setupAroundNow();
        ObjectNode status = status(null);
        status.putArray("slots").add(slot(1, true, false));

        sendStatus(setup, status.toString());

        assertThat(boxOf(setup).isOnline()).isTrue();
        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.UNKNOWN);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.UNKNOWN);
    }

    @Test
    void newerEventOfACategoryWinsOverTheSnapshotOfThatCategory() throws Exception {
        Setup setup = setupAroundNow();
        sendEvent(setup, EventType.DOOR_OPENED, 1, now.minusSeconds(10));

        sendSnapshot(setup, now.minusSeconds(20), slot(1, false, true));

        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.OPEN);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.IN_BOX);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.SLOT_STATE_RECONCILED);
    }

    @Test
    void olderEventArrivingAfterTheReconciledSnapshotIsKeptOnlyAsHistory() throws Exception {
        Setup setup = checkedInStay();
        sendSnapshot(setup, now, slot(1, false, true));
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.IN_BOX);

        sendEvent(setup, EventType.DOOR_OPENED, 1, now.minusSeconds(5));
        sendEvent(setup, EventType.KEY_REMOVED, 1, now.minusSeconds(4));

        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.IN_BOX);
        assertThat(eventTypesOf(setup)).contains(EventType.DOOR_OPENED, EventType.KEY_REMOVED);
    }

    @Test
    void unknownSlotsMissingSensorsAndDuplicatesAreIgnored() throws Exception {
        Setup setup = checkedInStay();
        ObjectNode partial = objectMapper.createObjectNode();
        partial.put("slot", 1);
        partial.putNull("doorOpen");

        sendSnapshot(setup, now, slot(7, true, true), partial, slot(1, false, false), slot(1, true, true));

        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.SLOT_STATE_RECONCILED);
    }

    @Test
    void oversizedSnapshotIsIgnored() throws Exception {
        Setup setup = checkedInStay();
        ObjectNode[] entries = new ObjectNode[65];
        for (int i = 0; i < entries.length; i++) {
            entries[i] = slot(1, true, true);
        }

        sendSnapshot(setup, now, entries);

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.SLOT_STATE_RECONCILED);
    }

    @Test
    void statusWithoutSnapshotKeepsTheStoredState() throws Exception {
        Setup setup = checkedInStay();

        sendStatus(setup, status(now).toString());

        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.SLOT_STATE_RECONCILED);
    }

    @Test
    void lastWillIsNotAffectedBySnapshotFields() throws Exception {
        Setup setup = checkedInStay();
        sendStatus(setup, status(now).toString());

        router.route(Topics.of(setup.deviceId(), Channel.STATUS),
                "{\"online\":false,\"at\":\"" + now + "\",\"slots\":[{\"slot\":1,\"doorOpen\":true,\"keyPresent\":true}]}");

        assertThat(boxOf(setup).isOnline()).isFalse();
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
    }

    //arrival pin, then door opened, key taken, door closed a minute ago: the guest is checked in
    private Setup checkedInStay() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        sendEvent(setup, EventType.DOOR_OPENED, 1, now.minusSeconds(60));
        sendEvent(setup, EventType.KEY_REMOVED, 1, now.minusSeconds(59));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, now.minusSeconds(58));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        return setup;
    }

    private void sendSnapshot(Setup setup, Instant at, ObjectNode... entries) {
        ObjectNode status = status(at);
        ArrayNode slots = status.putArray("slots");
        for (ObjectNode entry : entries) {
            slots.add(entry);
        }
        sendStatus(setup, status.toString());
    }

    private ObjectNode status(Instant at) {
        ObjectNode status = objectMapper.createObjectNode();
        status.put("online", true);
        status.put("firmware", "1.0.0");
        status.put("mode", "ONLINE");
        if (at != null) {
            status.put("at", at.toString());
        }
        return status;
    }

    private ObjectNode slot(int number, boolean doorOpen, boolean keyPresent) {
        ObjectNode entry = objectMapper.createObjectNode();
        entry.put("slot", number);
        entry.put("doorOpen", doorOpen);
        entry.put("keyPresent", keyPresent);
        return entry;
    }

    private Integer notificationsOf(Setup setup, String category) {
        return jdbc.queryForObject("select count(*) from owner_notifications n join key_boxes b on b.owner_id = n.owner_id "
                + "where b.id = ? and n.category = ?", Integer.class, UUID.fromString(setup.keyBoxId()), category);
    }
}
