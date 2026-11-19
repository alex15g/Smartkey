package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.smartkey.device.domain.DoorState;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyState;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationService;

//a stay ends only when the key is back in the box and the door is closed
class CheckOutDoorRuleIntegrationTest extends DeviceTestSupport {

    @Autowired
    private ReservationService reservations;

    private final Instant base = Instant.now().plus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

    @Test
    void keyReturnedBehindAnOpenDoorWaitsForTheDoorToClose() throws Exception {
        Setup setup = checkedInStay();

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(10));
        sendEvent(setup, EventType.KEY_RETURNED, 1, at(11));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.IN_BOX);
        assertThat(slotOf(setup).getDoorState()).isEqualTo(DoorState.OPEN);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);

        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(12));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
    }

    @Test
    void doorClosedBeforeKeyReturnedChecksOutWhenTheKeyArrives() throws Exception {
        Setup setup = checkedInStay();

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(10));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(11));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);

        sendEvent(setup, EventType.KEY_RETURNED, 1, at(12));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
    }

    @Test
    void keyReturnedStampedBeforeDoorClosedIsStillAppliedWhenItArrivesLate() throws Exception {
        Setup setup = checkedInStay();
        sendEvent(setup, EventType.DOOR_OPENED, 1, at(10));

        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(12));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        sendEvent(setup, EventType.KEY_RETURNED, 1, at(11));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.IN_BOX);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
    }

    @Test
    void doorNeverClosedKeepsTheStayOpenAndOverdueStillApplies() throws Exception {
        Setup setup = setupStay(Instant.now().minus(3, ChronoUnit.HOURS), Instant.now().minus(2, ChronoUnit.HOURS));
        //events inside the past stay, so the check-in candidate is found
        Instant inStay = Instant.now().minus(150, ChronoUnit.MINUTES);
        sendEvent(setup, EventType.DOOR_OPENED, 1, inStay.plusSeconds(1));
        sendEvent(setup, EventType.KEY_REMOVED, 1, inStay.plusSeconds(2));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, inStay.plusSeconds(3));
        sendEvent(setup, EventType.DOOR_OPENED, 1, inStay.plusSeconds(10));
        sendEvent(setup, EventType.KEY_RETURNED, 1, inStay.plusSeconds(11));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);

        reservations.markOverdue(Instant.now().minus(1, ChronoUnit.HOURS));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.OVERDUE);

        sendEvent(setup, EventType.DOOR_CLOSED, 1, inStay.plusSeconds(12));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
    }

    @Test
    void doorClosedWhileTheKeyIsWithTheGuestDoesNotCheckOut() throws Exception {
        Setup setup = checkedInStay();

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(10));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(11));

        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.WITH_GUEST);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
    }

    @Test
    void doorClosedBeforeTheGuestTookTheKeyDoesNotCheckOut() throws Exception {
        Setup setup = setupAroundNow();

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(2));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void repeatedEventsAfterCheckOutChangeNothing() throws Exception {
        Setup setup = checkedInStay();
        sendEvent(setup, EventType.DOOR_OPENED, 1, at(10));
        sendEvent(setup, EventType.KEY_RETURNED, 1, at(11));
        String closed = event(UUID.randomUUID(), EventType.DOOR_CLOSED, at(12));
        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), closed);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
        long version = reservationOf(setup).getVersion();

        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), closed);
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(13));
        sendEvent(setup, EventType.KEY_RETURNED, 1, at(14));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
        assertThat(reservationOf(setup).getVersion()).isEqualTo(version);
        assertThat(slotOf(setup).getKeyState()).isEqualTo(KeyState.IN_BOX);
    }

    //door opened, key removed, door closed
    private Setup checkedInStay() throws Exception {
        Setup setup = setupStay(Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().plus(3, ChronoUnit.HOURS));
        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(3));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        return setup;
    }

    private Instant at(int seconds) {
        return base.plusSeconds(seconds);
    }

    private String event(UUID messageId, EventType type, Instant occurredAt) {
        var node = objectMapper.createObjectNode();
        node.put("messageId", messageId.toString());
        node.put("type", type.name());
        node.put("slot", 1);
        node.put("occurredAt", occurredAt.toString());
        return node.toString();
    }
}
