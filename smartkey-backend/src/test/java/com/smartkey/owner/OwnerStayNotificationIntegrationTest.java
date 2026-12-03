package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.device.domain.EventType;
import com.smartkey.reservation.domain.ReservationStatus;

//r16: check-in, check-out and a power restore reach the owner in the portal only, never by email
//r18: the cleaning task starts when the key is really back, not at the planned check-out
class OwnerStayNotificationIntegrationTest extends DeviceTestSupport {

    private final Instant base = Instant.now().plus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

    @Test
    void checkInAndCheckOutNotifyTheOwnerOnlyInTheApp() throws Exception {
        Setup setup = setupStay(Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().plus(3, ChronoUnit.HOURS));
        checkInWithArrivalPin(setup, issueCode(setup), base.plusSeconds(1));

        assertThat(emailStatuses(setup, "RESERVATION_CHECKED_IN")).containsExactly("SKIPPED");
        assertThat(body(setup, "RESERVATION_CHECKED_IN")).contains("ion popescu").contains("cabana lac");
        assertThat(emailStatuses(setup, "RESERVATION_CHECKED_OUT")).isEmpty();

        sendEvent(setup, EventType.DOOR_OPENED, 1, base.plusSeconds(10));
        sendEvent(setup, EventType.KEY_RETURNED, 1, base.plusSeconds(11));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, base.plusSeconds(12));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);

        //repeated box events after the check-out do not repeat the notification
        sendEvent(setup, EventType.DOOR_CLOSED, 1, base.plusSeconds(13));

        assertThat(emailStatuses(setup, "RESERVATION_CHECKED_OUT")).containsExactly("SKIPPED");
        assertThat(emailStatuses(setup, "RESERVATION_CHECKED_IN")).containsExactly("SKIPPED");
        assertThat(entityOf(setup, "RESERVATION_CHECKED_OUT")).isEqualTo(UUID.fromString(setup.reservationId()));
    }

    @Test
    void earlyReturnSchedulesTheCleaningAtTheRealCheckOut() throws Exception {
        Setup setup = setupStay(Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().plus(3, ChronoUnit.HOURS));
        checkInWithArrivalPin(setup, issueCode(setup), base.plusSeconds(1));

        sendEvent(setup, EventType.DOOR_OPENED, 1, base.plusSeconds(10));
        sendEvent(setup, EventType.KEY_RETURNED, 1, base.plusSeconds(11));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, base.plusSeconds(12));

        assertThat(cleaningScheduledAt(setup)).isEqualTo(base.plusSeconds(12));
        assertThat(cleaningScheduledAt(setup)).isNotEqualTo(reservationOf(setup).getCheckOutAt());
    }

    @Test
    void lateReturnSchedulesTheCleaningWhenTheKeyIsBack() throws Exception {
        Setup setup = setupStay(Instant.now().minus(3, ChronoUnit.HOURS), Instant.now().minus(2, ChronoUnit.HOURS));
        Instant inStay = Instant.now().minus(150, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        checkInDirectly(setup, inStay);
        reservationService.markOverdue(Instant.now().minus(1, ChronoUnit.HOURS));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.OVERDUE);

        Instant returned = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        sendEvent(setup, EventType.DOOR_OPENED, 1, returned.minusSeconds(2));
        sendEvent(setup, EventType.KEY_RETURNED, 1, returned.minusSeconds(1));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, returned);

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
        assertThat(cleaningScheduledAt(setup)).isEqualTo(returned);
        assertThat(emailStatuses(setup, "RESERVATION_CHECKED_OUT")).containsExactly("SKIPPED");
    }

    @Test
    void powerRestoredIsAnInAppNoticeWhilePowerLostStaysAnEmailAlert() throws Exception {
        Setup setup = setupAroundNow();

        sendEvent(setup, EventType.POWER_LOST, null, base);
        sendEvent(setup, EventType.POWER_RESTORED, null, base.plusSeconds(30));

        assertThat(emailStatuses(setup, "DEVICE_POWER_RESTORED")).containsExactly("SKIPPED");
        assertThat(emailStatuses(setup, "DEVICE_POWER_LOST")).containsExactly("PENDING");
        assertThat(entityOf(setup, "DEVICE_POWER_RESTORED")).isEqualTo(UUID.fromString(setup.keyBoxId()));
    }

    private List<String> emailStatuses(Setup setup, String category) {
        return jdbc.queryForList("select email_status from owner_notifications where owner_id = ? and category = ?",
                String.class, boxOf(setup).getOwnerId(), category);
    }

    private String body(Setup setup, String category) {
        return jdbc.queryForObject("select body from owner_notifications where owner_id = ? and category = ?",
                String.class, boxOf(setup).getOwnerId(), category);
    }

    private UUID entityOf(Setup setup, String category) {
        return jdbc.queryForObject("select entity_id from owner_notifications where owner_id = ? and category = ?",
                UUID.class, boxOf(setup).getOwnerId(), category);
    }

    private Instant cleaningScheduledAt(Setup setup) {
        return jdbc.queryForObject("select scheduled_at from cleaning_tasks where reservation_id = ?",
                Timestamp.class, UUID.fromString(setup.reservationId())).toInstant();
    }
}
