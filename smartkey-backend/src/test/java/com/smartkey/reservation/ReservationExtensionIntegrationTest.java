package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.device.domain.EventType;
import com.smartkey.reservation.domain.ReservationStatus;

//r5: the owner extends a checked in stay by whole days, the pins and the key stay as they are
class ReservationExtensionIntegrationTest extends DeviceTestSupport {

    private static final ZoneId PROPERTY_ZONE = ZoneId.of("Europe/Bucharest");
    private static final String MESSAGE_KEY = newMessageKey();
    private static final String PRICING = """
            {"currency":"RON","baseNightPrice":200,"weekendNightPrice":200,"cleaningFee":100,
             "extraGuestFee":0,"includedGuests":2,"minNights":1,"longStayNights":30,
             "longStayDiscountPercent":10}
            """;

    private final Instant base = Instant.now().plus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

    @DynamicPropertySource
    static void messagingProperties(DynamicPropertyRegistry registry) {
        registry.add("smartkey.messaging.encryption-key", () -> MESSAGE_KEY);
        registry.add("smartkey.messaging.encryption-key-id", () -> "test-runtime-key");
    }

    @Test
    void extensionMovesCheckOutAndWindowsKeepsThePinsAndTellsTheGuestOnce() throws Exception {
        Setup setup = checkedInStay();
        UUID id = UUID.fromString(setup.reservationId());
        Map<String, Object> before = activeCode(id);
        Instant oldCheckOut = stored(id, "check_out_at");
        BigDecimal oldTotal = total(id);
        Instant oldLinkExpiry = stored(id, "expires_at", "reservation_guest_links", "reservation_id");

        extend(setup, 3).andExpect(status().isOk()).andExpect(jsonPath("$.priceRecalculated").value(true))
                .andExpect(jsonPath("$.reservation.status").value("CHECKED_IN"));

        Instant newCheckOut = oldCheckOut.atZone(PROPERTY_ZONE).plusDays(3).toInstant();
        assertThat(stored(id, "check_out_at")).isEqualTo(newCheckOut);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);
        //same pins, only the windows moved: the departure pin works until the new check-out plus the grace
        Map<String, Object> after = activeCode(id);
        assertThat(after.get("arrival_code_hmac")).isEqualTo(before.get("arrival_code_hmac"));
        assertThat(after.get("departure_code_hmac")).isEqualTo(before.get("departure_code_hmac"));
        assertThat(((Timestamp) after.get("departure_until")).toInstant()).isEqualTo(newCheckOut.plus(Duration.ofHours(2)));
        //the price follows the longer stay, the audit records it
        assertThat(total(id)).isGreaterThan(oldTotal);
        assertThat(count("select count(*) from owner_audit_log where owner_id = ? and action = 'RESERVATION_EXTENDED' "
                + "and entity_id = ?", boxOf(setup).getOwnerId(), id)).isEqualTo(1);
        //one change email with the new check-out, one waiting departure reminder planned for the new day
        assertThat(count("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D7_RESERVATION_CHANGED' and status in ('PENDING', 'SCHEDULED')", id))
                .isEqualTo(1);
        assertThat(count("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D5_DEPARTURE_REMINDER' and status in ('PENDING', 'SCHEDULED')", id))
                .isEqualTo(1);
        assertThat(stored(id, "scheduled_at", "guest_messages", "reservation_id", "D5_DEPARTURE_REMINDER",
                "status in ('PENDING', 'SCHEDULED')")).isEqualTo(newCheckOut.minus(Duration.ofHours(24)));
        //the same link stays valid through the longer stay
        assertThat(stored(id, "expires_at", "reservation_guest_links", "reservation_id")).isAfter(oldLinkExpiry)
                .isEqualTo(newCheckOut.plus(Duration.ofDays(7)));
    }

    @Test
    void cleaningStartsAtTheRealCheckOutAfterAnExtension() throws Exception {
        Setup setup = checkedInStay();
        UUID id = UUID.fromString(setup.reservationId());
        extend(setup, 2).andExpect(status().isOk());
        assertThat(count("select count(*) from cleaning_tasks where reservation_id = ?", id)).isZero();

        sendEvent(setup, EventType.DOOR_OPENED, 1, base.plusSeconds(10));
        sendEvent(setup, EventType.KEY_RETURNED, 1, base.plusSeconds(11));
        sendEvent(setup, EventType.DOOR_CLOSED, 1, base.plusSeconds(12));

        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
        assertThat(stored(id, "scheduled_at", "cleaning_tasks", "reservation_id")).isEqualTo(base.plusSeconds(12));
    }

    @Test
    void aFollowingReservationBlocksTheExtensionAndNothingChanges() throws Exception {
        Setup setup = checkedInStay();
        UUID id = UUID.fromString(setup.reservationId());
        Instant oldCheckOut = stored(id, "check_out_at");
        Map<String, Object> before = activeCode(id);
        createReservation(setup.token(), setup.cabinId(), oldCheckOut, oldCheckOut.plus(2, ChronoUnit.DAYS));

        extend(setup, 1).andExpect(status().isConflict());

        assertThat(stored(id, "check_out_at")).isEqualTo(oldCheckOut);
        assertThat(activeCode(id).get("departure_until")).isEqualTo(before.get("departure_until"));
        assertThat(count("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D7_RESERVATION_CHANGED'", id)).isZero();
    }

    @Test
    void aPriceSetByHandIsKeptAndTheResponseSaysSo() throws Exception {
        Setup setup = checkedInStay();
        UUID id = UUID.fromString(setup.reservationId());
        mvc.perform(put("/api/reservations/" + id + "/payments/price")
                        .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"totalPrice\":500}"))
                .andExpect(status().isOk());

        extend(setup, 2).andExpect(status().isOk()).andExpect(jsonPath("$.priceRecalculated").value(false));

        assertThat(total(id)).isEqualByComparingTo("500");
    }

    @Test
    void onlyACheckedInStayOfTheOwnerWithValidDaysCanBeExtended() throws Exception {
        Setup confirmed = setupAroundNow();
        extend(confirmed, 1).andExpect(status().isUnprocessableEntity());

        Setup checkedIn = checkedInStay();
        extend(checkedIn, 0).andExpect(status().isBadRequest());
        extend(checkedIn, 91).andExpect(status().isBadRequest());
        mvc.perform(post("/api/reservations/" + checkedIn.reservationId() + "/extend")
                        .header("Authorization", "Bearer " + createVerifiedOwnerToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"days\":1}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservations/" + checkedIn.reservationId() + "/extend")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"days\":1}"))
                .andExpect(status().isUnauthorized());
        assertThat(stored(UUID.fromString(checkedIn.reservationId()), "check_out_at"))
                .isEqualTo(reservationOf(checkedIn).getCheckOutAt());
    }

    //a priced stay checked in through the real flow: arrival pin, door opened, key removed, door closed
    private Setup checkedInStay() throws Exception {
        Setup setup = setupStay(Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().plus(3, ChronoUnit.HOURS),
                PRICING);
        checkInWithArrivalPin(setup, issueCode(setup), base.plusSeconds(1));
        return setup;
    }

    private ResultActions extend(Setup setup, int days) throws Exception {
        return mvc.perform(post("/api/reservations/" + setup.reservationId() + "/extend")
                .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"days\":" + days + "}"));
    }

    private Map<String, Object> activeCode(UUID reservationId) {
        return jdbc.queryForMap("select * from access_codes where reservation_id = ? and revoked_at is null",
                reservationId);
    }

    private BigDecimal total(UUID id) {
        return jdbc.queryForObject("select total_price from reservations where id = ?", BigDecimal.class, id);
    }

    private Instant stored(UUID id, String column) {
        return stored(id, column, "reservations", "id");
    }

    private Instant stored(UUID id, String column, String table, String idColumn) {
        return jdbc.queryForObject("select " + column + " from " + table + " where " + idColumn + " = ?",
                Timestamp.class, id).toInstant();
    }

    private Instant stored(UUID id, String column, String table, String idColumn, String type, String filter) {
        return jdbc.queryForObject("select " + column + " from " + table + " where " + idColumn + " = ? "
                + "and message_type = '" + type + "' and " + filter, Timestamp.class, id).toInstant();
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
