package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.EventType;
import com.smartkey.reservation.domain.ReservationStatus;

//the arrival pin is used up when the key leaves the box and the door closes (check-in), not when the door opens
class ArrivalPinCheckInIntegrationTest extends DeviceTestSupport {

    private final Instant base = Instant.now().plus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

    @Test
    void pinAcceptedWithTheKeyMissingOpensKeepsThePhaseAndAlertsTheOwner() throws Exception {
        Setup setup = setupAroundNow();
        String[] codes = issueBothCodes(setup);
        //a staff member took the key earlier
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(0));

        scan(setup, codes[0]);

        assertThat(unlocks(setup)).hasSize(1);
        assertThat(unlocks(setup).get(0).getAccessPhase().name()).isEqualTo("ARRIVAL");
        assertThat(arrivalConsumedAt(setup)).isNull();
        assertThat(eventTypesOf(setup)).contains(EventType.ARRIVAL_KEY_MISSING);
        List<String> bodies = jdbc.queryForList("select body from owner_notifications where owner_id = ? and category = ?",
                String.class, boxOf(setup).getOwnerId(), "DEVICE_ARRIVAL_KEY_MISSING");
        assertThat(bodies).hasSize(1);
        assertThat(bodies.get(0)).doesNotContain(codes[0]).doesNotContain(codes[1]);
        //the same pin opens again
        scan(setup, codes[0]);
        assertThat(unlocks(setup)).hasSize(2);
    }

    @Test
    void pinAcceptedWithTheKeyInTheBoxRaisesNoAlert() throws Exception {
        Setup setup = setupAroundNow();
        jdbc.update("update slots set key_state = 'IN_BOX' where key_box_id = ?", UUID.fromString(setup.keyBoxId()));

        scan(setup, issueCode(setup));

        assertThat(unlocks(setup)).hasSize(1);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.ARRIVAL_KEY_MISSING);
    }

    @Test
    void doorNeverOpenedAfterTheUnlockLeavesThePinUsable() throws Exception {
        Setup setup = setupAroundNow();
        String code = issueCode(setup);

        scan(setup, code);
        DeviceCommand first = unlocks(setup).get(0);
        sendAck(setup, first.getId(), "OK");
        scan(setup, code);

        assertThat(unlocks(setup)).hasSize(2);
        assertThat(arrivalConsumedAt(setup)).isNull();
    }

    @Test
    void rejectedUnlockNeverUsesUpTheArrivalPin() throws Exception {
        Setup setup = setupAroundNow();
        String code = issueCode(setup);

        scan(setup, code);
        sendAck(setup, unlocks(setup).get(0).getId(), "REJECTED");
        scan(setup, code);

        assertThat(unlocks(setup)).hasSize(2);
        assertThat(arrivalConsumedAt(setup)).isNull();
    }

    @Test
    void keyRemovedWhileTheDoorIsStillOpenLeavesThePinUsable() throws Exception {
        Setup setup = setupAroundNow();
        String code = issueCode(setup);
        scan(setup, code);

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));
        scan(setup, code);

        assertThat(unlocks(setup)).hasSize(2);
        assertThat(arrivalConsumedAt(setup)).isNull();
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void keyRemovedAndDoorClosedUseUpThePinAndTheDeparturePinTakesOver() throws Exception {
        Setup setup = setupAroundNow();
        String[] codes = issueBothCodes(setup);
        scan(setup, codes[0]);

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(3));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(arrivalConsumedAt(setup)).isNotNull();
        int unlocksBefore = unlocks(setup).size();
        scan(setup, codes[0]);
        assertThat(unlocks(setup)).hasSize(unlocksBefore);
        assertThat(eventTypesOf(setup)).contains(EventType.SCAN_REJECTED);

        scan(setup, codes[1]);
        assertThat(unlocks(setup)).hasSize(unlocksBefore + 1);
        assertThat(unlocks(setup).get(0).getAccessPhase().name()).isEqualTo("DEPARTURE");
    }

    @Test
    void twoSimultaneousScansWithTheSamePinBothOpenAndTheCheckInHappensOnce() throws Exception {
        Setup setup = setupAroundNow();
        String code = issueCode(setup);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<?> first = pool.submit(() -> {
            ready.countDown();
            go.await();
            scan(setup, code);
            return null;
        });
        Future<?> second = pool.submit(() -> {
            ready.countDown();
            go.await();
            scan(setup, code);
            return null;
        });
        ready.await();
        go.countDown();
        first.get(30, TimeUnit.SECONDS);
        second.get(30, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(unlocks(setup)).hasSize(2);
        assertThat(arrivalConsumedAt(setup)).isNull();

        sendEvent(setup, EventType.DOOR_OPENED, 1, at(1));
        sendEvent(setup, EventType.KEY_REMOVED, 1, at(2));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, at(3));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(arrivalConsumedAt(setup)).isNotNull();
        scan(setup, code);
        assertThat(unlocks(setup)).hasSize(2);
    }

    private List<DeviceCommand> unlocks(Setup setup) {
        return commandsOf(setup).stream().filter(command -> command.getType() == CommandType.UNLOCK).toList();
    }

    private Object arrivalConsumedAt(Setup setup) {
        return jdbc.queryForList("select arrival_consumed_at from access_codes where reservation_id = ? "
                + "and revoked_at is null", UUID.fromString(setup.reservationId())).get(0).get("arrival_consumed_at");
    }

    private Instant at(int seconds) {
        return base.plusSeconds(seconds);
    }
}
