package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.messaging.service.GuestReservationLinkService;
import com.smartkey.reservation.service.ReservationProperties;

//with a larger maximum shift an early check-in can be asked for before the codes email time (09:00 on arrival day)
//the default shift of 6 hours never reaches that time, so this needs its own configuration
//a @Nested class cannot do it: its mvc field would still belong to the default context
@TestPropertySource(properties = "smartkey.reservation.stay-time-max-shift=10h")
class Fn11LargerMaximumShiftIntegrationTest extends DeviceTestSupport {

    private static final ZoneId ZONE = ZoneId.of("Europe/Bucharest");
    private static final String MESSAGE_KEY = newMessageKey();

    @Autowired
    private GuestReservationLinkService links;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private ReservationProperties reservationProperties;

    @DynamicPropertySource
    static void messagingProperties(DynamicPropertyRegistry registry) {
        registry.add("smartkey.messaging.encryption-key", () -> MESSAGE_KEY);
        registry.add("smartkey.messaging.encryption-key-id", () -> "test-runtime-key");
        registry.add("smartkey.rate-limit.guest-link-stay-request-per-ip", () -> "1000");
    }

    @Test
    void earlyCheckInApprovalMovesTheWaitingCodesEmailToTheNewArrival() throws Exception {
        assertThat(reservationProperties.stayTimeMaxShift()).isEqualTo(java.time.Duration.ofHours(10));
        Setup setup = stay();
        UUID id = UUID.fromString(setup.reservationId());
        String guest = guestToken(id);
        assertThat(waitingTime(id, "D4_ACCESS_CODES")).isEqualTo(at(day(20), 9, 0));

        guestRequest(guest, "07:00").andExpect(status().isCreated());
        approve(setup, id).andExpect(status().isOk());

        assertThat(storedInstant(id, "check_in_at")).isEqualTo(at(day(20), 7, 0));
        assertThat(waitingTime(id, "D4_ACCESS_CODES")).isEqualTo(at(day(20), 7, 0));
    }

    @Test
    void aRequestBeyondTheLargerShiftIsStillRefused() throws Exception {
        Setup setup = stay();
        String guest = guestToken(UUID.fromString(setup.reservationId()));

        //15:00 minus 10 hours is the earliest time, one minute earlier is refused
        guestRequest(guest, "04:59").andExpect(status().isUnprocessableEntity());
        guestRequest(guest, "05:00").andExpect(status().isCreated());
    }

    //a manual reservation is confirmed at once, 15:00 in and 11:00 out in the property timezone
    private Setup stay() throws Exception {
        return setupStay(at(day(20), 15, 0), at(day(22), 11, 0));
    }

    private String guestToken(UUID reservationId) {
        String url = new TransactionTemplate(transactions).execute(status -> links.urlFor(reservationId));
        return url.substring(url.lastIndexOf('/') + 1);
    }

    private ResultActions guestRequest(String token, String time) throws Exception {
        return mvc.perform(post("/api/public/reservations/" + token + "/stay-time-requests")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"EARLY_CHECK_IN\",\"time\":\"" + time + "\"}"));
    }

    private ResultActions approve(Setup setup, UUID reservationId) throws Exception {
        UUID requestId = jdbc.queryForObject("select id from stay_time_requests where reservation_id = ? "
                + "and status = 'PENDING'", UUID.class, reservationId);
        return mvc.perform(post("/api/reservations/" + reservationId + "/stay-time-requests/" + requestId
                + "/approve").header("Authorization", "Bearer " + setup.token()));
    }

    private Instant storedInstant(UUID reservationId, String column) {
        return jdbc.queryForObject("select " + column + " from reservations where id = ?", Timestamp.class,
                reservationId).toInstant();
    }

    private Instant waitingTime(UUID reservationId, String type) {
        return jdbc.queryForObject("select scheduled_at from guest_messages where reservation_id = ? "
                + "and message_type = ? and status in ('SCHEDULED', 'PENDING') order by revision desc limit 1",
                Timestamp.class, reservationId, type).toInstant();
    }

    private static LocalDate day(int daysFromNow) {
        return LocalDate.now(ZONE).plusDays(daysFromNow);
    }

    private static Instant at(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(ZONE).toInstant();
    }

    private static String newMessageKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
