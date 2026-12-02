package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.domain.DoorState;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyState;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.reservation.domain.ReservationStatus;

//the box hands out a key only behind an open door: door opened, key removed, door closed
class KeyRemovedConsistencyIntegrationTest extends DeviceTestSupport {

    //after the scans of the test, a scan is a slot event too and older events would be stale
    private final Instant base = Instant.now().plus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

    @Test
    void openRemoveCloseChecksTheGuestIn() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(3));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.KEY_STATE_CONFLICT, EventType.UNAUTHORIZED_DOOR_OPEN);
    }

    @Test
    void keyRemovedBehindAClosedDoorChangesNothingAndAlertsTheOwner() throws Exception {
        Setup setup = setupAroundNow();
        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(2));

        sendEvent(setup, EventType.KEY_REMOVED, 1, at(3));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.UNKNOWN);
        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(eventTypesOf(setup)).contains(EventType.KEY_REMOVED).containsOnlyOnce(EventType.KEY_STATE_CONFLICT);
        assertThat(jdbc.queryForObject("select count(*) from owner_notifications n join key_boxes b on b.owner_id = n.owner_id "
                + "where b.id = ? and n.category = 'DEVICE_KEY_STATE_CONFLICT'", Integer.class,
                UUID.fromString(setup.keyBoxId()))).isEqualTo(1);
    }

    @Test
    void validSequenceAfterARejectedKeyEventIsStillApplied() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(1));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(3));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(4));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(5));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(eventTypesOf(setup)).containsOnlyOnce(EventType.KEY_STATE_CONFLICT);
    }

    @Test
    void repeatedKeyRemovedWithANewIdDoesNotChangeTheStateAgain() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));
        long versionBeforeTheRepeat = reservationOf(setup).getVersion();

        sendEvent(setup, EventType.KEY_REMOVED, 1, at(3));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(reservationOf(setup).getVersion()).isEqualTo(versionBeforeTheRepeat);
        assertThat(eventTypesOf(setup).stream().filter(type -> type == EventType.KEY_REMOVED)).hasSize(2);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.KEY_STATE_CONFLICT);

        //the door close of the same opening completes the check-in once
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(4));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
    }

    @Test
    void sameMessageDeliveredTwiceIsStoredOnce() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        String message = event(UUID.randomUUID(), EventType.KEY_REMOVED, at(2));

        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), message);
        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), message);
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(3));

        assertThat(eventTypesOf(setup)).containsOnlyOnce(EventType.KEY_REMOVED);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
    }

    @Test
    void keyRemovedBeforeAnyDoorReportIsAcceptedBecauseTheDoorStateIsUnknown() throws Exception {
        Setup setup = setupAroundNow();
        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.UNKNOWN);

        sendEvent(setup, EventType.KEY_REMOVED, 1, at(1));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        //no opening started this removal, so the stay is not checked in
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void lateKeyRemovedCannotOverwriteANewerReturn() throws Exception {
        Setup setup = setupStay(Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().plus(3, ChronoUnit.HOURS));
        checkInWithArrivalPin(setup, issueCode(setup), at(1));
        scan(setup, issueDepartureCode(setup));
        sendEvent(setup, EventType.DOOR_OPENED, 1, at(10));
        sendEvent(setup, EventType.KEY_RETURNED, 1, at(11));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(12));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);

        //an old removal that reaches the server late, with a new id after a box restart
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));
        sendEvent(setup, EventType.DOOR_OPENED, 1, at(4));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.IN_BOX);
        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.CLOSED);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
    }

    private Instant at(int seconds) {
        return base.plusSeconds(seconds);
    }

    private String event(UUID messageId, EventType type, Instant occurredAt) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", messageId.toString());
        node.put("type", type.name());
        node.put("slot", 1);
        node.put("occurredAt", occurredAt.toString());
        return node.toString();
    }
}
