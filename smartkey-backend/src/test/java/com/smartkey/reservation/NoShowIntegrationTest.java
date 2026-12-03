package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationStatus;

//r19: a confirmed stay whose window passed (check-out plus the departure grace) without a check-in becomes NO_SHOW
class NoShowIntegrationTest extends DeviceTestSupport {

    private static final java.time.Duration GRACE = java.time.Duration.ofHours(2);
    private static final String MESSAGE_KEY = newMessageKey();

    //with a key the guest messages and the guest link are real, so stopping them is really tested
    @DynamicPropertySource
    static void messagingProperties(DynamicPropertyRegistry registry) {
        registry.add("smartkey.messaging.encryption-key", () -> MESSAGE_KEY);
        registry.add("smartkey.messaging.encryption-key-id", () -> "test-runtime-key");
    }

    @Test
    void closesAMissedStayRevokesPinsStopsMessagesAndNotifiesTheOwnerInTheAppOnly() throws Exception {
        Setup setup = missedStay();
        UUID id = UUID.fromString(setup.reservationId());

        assertThat(reservationService.markNoShow(Instant.now().minus(GRACE))).isGreaterThanOrEqualTo(1);

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.NO_SHOW);
        assertThat(count("select count(*) from access_codes where reservation_id = ? and revoked_at is null", id))
                .isZero();
        //no waiting message is left and no email was created for the guest
        assertThat(count("select count(*) from guest_messages where reservation_id = ? "
                + "and status = 'CANCELLED'", id)).isGreaterThanOrEqualTo(3);
        assertThat(count("select count(*) from guest_messages where reservation_id = ? "
                + "and status in ('SCHEDULED', 'PENDING', 'RETRYING', 'PROCESSING')", id)).isZero();
        assertThat(count("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type in ('D7_CANCELLATION', 'D7_RESERVATION_CHANGED')", id)).isZero();
        assertThat(jdbc.queryForObject("select revoked_at from reservation_guest_links where reservation_id = ?",
                Timestamp.class, id)).isNotNull();
        assertThat(jdbc.queryForList("select email_status from owner_notifications where owner_id = ? "
                + "and category = 'RESERVATION_NO_SHOW' and source_id = ?", String.class,
                boxOf(setup).getOwnerId(), id)).containsExactly("SKIPPED");

        //a second run changes nothing and does not repeat the notification
        reservationService.markNoShow(Instant.now().minus(GRACE));
        assertThat(count("select count(*) from owner_notifications where category = 'RESERVATION_NO_SHOW' "
                + "and source_id = ?", id)).isEqualTo(1);
    }

    @Test
    void aNoShowCannotBeCancelledAndItsDatesAreFreeAgain() throws Exception {
        Setup setup = missedStay();
        Instant checkIn = stored(setup, "check_in_at");
        Instant checkOut = stored(setup, "check_out_at");
        reservationService.markNoShow(Instant.now().minus(GRACE));

        mvc.perform(post("/api/reservations/" + setup.reservationId() + "/cancel")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().is4xxClientError());
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.NO_SHOW);

        //the same cabin and period can be booked again
        createReservation(setup.token(), setup.cabinId(), checkIn, checkOut);
    }

    @Test
    void staysInsideTheGraceAndCheckedInStaysAreLeftAlone() throws Exception {
        //confirmed and the check-out was one hour ago, still inside the two hour grace
        Setup inGrace = setupStay(Instant.now().minus(5, ChronoUnit.HOURS), Instant.now().minus(1, ChronoUnit.HOURS));
        //checked in and long past its check-out: the overdue job handles it, never the no-show job
        Setup checkedIn = setupStay(Instant.now().minus(7, ChronoUnit.HOURS), Instant.now().minus(5, ChronoUnit.HOURS));
        checkInDirectly(checkedIn, Instant.now().minus(390, ChronoUnit.MINUTES));

        reservationService.markNoShow(Instant.now().minus(GRACE));

        assertThat(reservationOf(inGrace).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(reservationOf(checkedIn).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        assertThat(count("select count(*) from owner_notifications where category = 'RESERVATION_NO_SHOW' "
                + "and source_id in (?, ?)", UUID.fromString(inGrace.reservationId()),
                UUID.fromString(checkedIn.reservationId()))).isZero();
    }

    @Test
    void aNoShowIsAnonymizedLikeAFinishedStay() throws Exception {
        Setup setup = missedStay();
        reservationService.markNoShow(Instant.now().minus(GRACE));
        UUID id = UUID.fromString(setup.reservationId());

        assertThat(reservationRepository.findDueForAnonymization(Instant.now().plus(1, ChronoUnit.DAYS), 100_000))
                .contains(id);
        Reservation reservation = reservationOf(setup);
        reservation.anonymize(Instant.now());
        assertThat(reservation.getGuestName()).isEqualTo(Reservation.ANONYMIZED_NAME);
        assertThat(reservation.getGuestEmail()).isEqualTo(Reservation.ANONYMIZED_EMAIL);
    }

    //a confirmed stay with a pin and its scheduled messages, moved afterwards to a window that is over
    //the pin can only be issued while the stay is still ahead
    private Setup missedStay() throws Exception {
        Instant checkIn = Instant.now().plus(10, ChronoUnit.DAYS);
        Setup setup = setupStay(checkIn, checkIn.plus(2, ChronoUnit.DAYS));
        issueCode(setup);
        jdbc.update("update reservations set check_in_at = ?, check_out_at = ? where id = ?",
                Timestamp.from(Instant.now().minus(3, ChronoUnit.DAYS)),
                Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)), UUID.fromString(setup.reservationId()));
        return setup;
    }

    private Instant stored(Setup setup, String column) {
        return jdbc.queryForObject("select " + column + " from reservations where id = ?", Timestamp.class,
                UUID.fromString(setup.reservationId())).toInstant();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private static String newMessageKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
