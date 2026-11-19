package com.smartkey.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import com.smartkey.device.DeviceTestSupport;

//s-3: finished reservations lose the guest data, dates and money stay for the reports
class GuestAnonymizationIntegrationTest extends DeviceTestSupport {

    private static final String GUEST_NAME = "test guest";
    private static final String PRICING = """
            {"currency":"RON","baseNightPrice":200,"weekendNightPrice":250,"cleaningFee":100,
             "extraGuestFee":30,"includedGuests":2,"minNights":1,"longStayNights":5,
             "longStayDiscountPercent":10}
            """;

    private static final String MESSAGE_KEY = newMessageKey();

    @Autowired
    private GuestAnonymizationScheduler scheduler;

    //the guest link and the messages are encrypted, so the booking needs a key
    @DynamicPropertySource
    static void messagingProperties(DynamicPropertyRegistry registry) {
        registry.add("smartkey.messaging.encryption-key", () -> MESSAGE_KEY);
        registry.add("smartkey.messaging.encryption-key-id", () -> "test-runtime-key");
    }

    private static String newMessageKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    private record Booking(String token, String cabinId, UUID reservationId, String email, String linkToken) {
    }

    @Test
    void ownerAnonymizesAFinishedBookingEverywhere() throws Exception {
        Booking booking = publicBooking(200);
        UUID id = booking.reservationId();
        jdbc.update("update reservations set guest_notes = 'allergic to nuts', owner_note = 'calls often' where id = ?", id);
        jdbc.update("insert into stay_time_requests (id, reservation_id, kind, requested_at, original_at, guest_note, "
                + "status, created_at) values (?, ?, 'EARLY_CHECK_IN', now(), now(), 'private note', 'REJECTED', now())",
                UUID.randomUUID(), id);
        //checked out keeps the guest link alive, so the revoke is really tested
        jdbc.update("update reservations set status = 'CHECKED_OUT', decision_reason = 'no dates' where id = ?", id);
        assertThat(count("select count(*) from owner_notifications where entity_id = ? and body like ?", id,
                "%" + GUEST_NAME + "%")).isPositive();
        assertThat(count("select count(*) from guest_messages where reservation_id = ? and recipient_email = ?", id,
                booking.email())).isPositive();
        mvc.perform(get("/api/public/reservations/" + booking.linkToken())).andExpect(status().isOk());

        mvc.perform(post("/api/reservations/" + id + "/anonymize").header("Authorization", bearer(booking.token())))
                .andExpect(status().isOk());

        Map<String, Object> row = jdbc.queryForMap("select guest_name, guest_email, guest_notes, owner_note, "
                + "decision_reason, status, anonymized_at, privacy_accepted_at, privacy_notice_version "
                + "from reservations where id = ?", id);
        assertThat(row.get("guest_name")).isEqualTo("Anonimizat");
        assertThat(row.get("guest_email")).isEqualTo("anonymized@invalid");
        assertThat(row.get("guest_notes")).isNull();
        assertThat(row.get("owner_note")).isNull();
        assertThat(row.get("anonymized_at")).isNotNull();
        //the decision, the status and the consent proof stay
        assertThat(row.get("decision_reason")).isEqualTo("no dates");
        assertThat(row.get("status")).isEqualTo("CHECKED_OUT");
        assertThat(row.get("privacy_accepted_at")).isNotNull();
        assertThat(row.get("privacy_notice_version")).isNotNull();
        assertThat(count("select count(*) from guest_messages where reservation_id = ? and recipient_email <> ?", id,
                "anonymized@invalid")).isZero();
        assertThat(count("select count(*) from guest_messages where reservation_id = ? and "
                + "status in ('SCHEDULED','PENDING','RETRYING','PROCESSING')", id)).isZero();
        assertThat(count("select count(*) from guest_messages where reservation_id = ? and encrypted_payload is not null",
                id)).isZero();
        assertThat(count("select count(*) from stay_time_requests where reservation_id = ? and guest_note is not null",
                id)).isZero();
        assertThat(count("select count(*) from owner_notifications where entity_id = ? and body like ?", id,
                "%" + GUEST_NAME + "%")).isZero();
        assertThat(count("select count(*) from reservation_guest_links where reservation_id = ? "
                + "and revoked_at is not null and token_ciphertext is null", id)).isEqualTo(1);
        mvc.perform(get("/api/public/reservations/" + booking.linkToken())).andExpect(status().isNotFound());
    }

    @Test
    void anonymizingTwiceKeepsOneAuditEntryWithoutPersonalData() throws Exception {
        Booking booking = publicBooking(210);
        UUID id = booking.reservationId();
        reject(booking);

        anonymize(booking).andExpect(status().isOk());
        anonymize(booking).andExpect(status().isOk());

        List<String> details = jdbc.queryForList("select detail from owner_audit_log where entity_id = ? "
                + "and action = 'RESERVATION_ANONYMIZED'", String.class, id);
        assertThat(details).containsExactly("trigger=OWNER");
        String allAudit = String.join(" ", jdbc.queryForList("select coalesce(detail, '') from owner_audit_log "
                + "where entity_id = ?", String.class, id));
        assertThat(allAudit).doesNotContain(booking.email()).doesNotContain(GUEST_NAME);
    }

    @Test
    void activeReservationsAreRefusedAndKeepTheirData() throws Exception {
        Booking booking = publicBooking(220);

        for (String status : List.of("PENDING", "CONFIRMED", "CHECKED_IN", "OVERDUE")) {
            jdbc.update("update reservations set status = ? where id = ?", status, booking.reservationId());
            anonymize(booking).andExpect(status().isUnprocessableEntity());
            assertThat(jdbc.queryForObject("select guest_name from reservations where id = ?", String.class,
                    booking.reservationId())).isEqualTo(GUEST_NAME);
        }
        assertThat(count("select count(*) from owner_audit_log where entity_id = ? and action = 'RESERVATION_ANONYMIZED'",
                booking.reservationId())).isZero();
    }

    @Test
    void anotherOwnerGetsA404AndNothingChanges() throws Exception {
        Booking booking = publicBooking(230);
        reject(booking);
        String other = registerAndGetToken();

        mvc.perform(post("/api/reservations/" + booking.reservationId() + "/anonymize")
                        .header("Authorization", bearer(other)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservations/" + UUID.randomUUID() + "/anonymize")
                        .header("Authorization", bearer(booking.token())))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservations/" + booking.reservationId() + "/anonymize"))
                .andExpect(status().isUnauthorized());

        assertThat(jdbc.queryForObject("select anonymized_at from reservations where id = ?", Timestamp.class,
                booking.reservationId())).isNull();
    }

    @Test
    void retentionJobAnonymizesOnlyFinishedReservationsPastTheRetentionPeriod() throws Exception {
        String token = registerAndGetToken();
        UUID oldCheckedOut = aged(token, "CHECKED_OUT", 400);
        UUID oldCancelled = aged(token, "CANCELLED", 400);
        UUID oldRejected = aged(token, "REJECTED", 400);
        UUID recentCheckedOut = aged(token, "CHECKED_OUT", 10);
        List<UUID> oldActive = List.of(aged(token, "PENDING", 400), aged(token, "CONFIRMED", 400),
                aged(token, "CHECKED_IN", 400), aged(token, "OVERDUE", 400));

        assertThat(scheduler.run()).isGreaterThanOrEqualTo(3);

        for (UUID id : List.of(oldCheckedOut, oldCancelled, oldRejected)) {
            assertThat(guestName(id)).isEqualTo("Anonimizat");
            assertThat(count("select count(*) from owner_audit_log where entity_id = ? and action = "
                    + "'RESERVATION_ANONYMIZED' and detail = 'trigger=RETENTION'", id)).isEqualTo(1);
        }
        assertThat(guestName(recentCheckedOut)).isEqualTo("ion popescu");
        oldActive.forEach(id -> assertThat(guestName(id)).isEqualTo("ion popescu"));

        //a second run finds nothing new for these reservations
        scheduler.run();
        assertThat(count("select count(*) from owner_audit_log where entity_id = ? and action = "
                + "'RESERVATION_ANONYMIZED'", oldCheckedOut)).isEqualTo(1);
    }

    @Test
    void reportTotalsAreIdenticalBeforeAndAfterAnonymization() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        mvc.perform(put("/api/cabins/" + cabinId + "/pricing").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(PRICING))
                .andExpect(status().isOk());
        String reservationId = createReservation(token, cabinId, Instant.parse("2027-03-09T13:00:00Z"),
                Instant.parse("2027-03-11T09:00:00Z"));
        mvc.perform(post("/api/reservations/" + reservationId + "/payments").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":150,\"method\":\"CASH\",\"receivedAt\":\"2027-03-01T10:00:00Z\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/reservations/" + reservationId + "/refunds").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":20,\"method\":\"CASH\",\"refundedAt\":\"2027-03-05T10:00:00Z\","
                                + "\"note\":\"goodwill\"}"))
                .andExpect(status().isOk());
        jdbc.update("update reservations set status = 'CHECKED_OUT' where id = ?::uuid", reservationId);
        String before = report(token);
        assertThat(before).contains("\"collected\":130");

        mvc.perform(post("/api/reservations/" + reservationId + "/anonymize").header("Authorization", bearer(token)))
                .andExpect(status().isOk());

        assertThat(report(token)).isEqualTo(before);
        assertThat(count("select count(*) from reservation_payments where reservation_id = ?::uuid and amount = 150",
                reservationId)).isEqualTo(1);
        assertThat(count("select count(*) from reservation_refunds where reservation_id = ?::uuid and note = 'goodwill'",
                reservationId)).isEqualTo(1);
    }

    private String report(String token) throws Exception {
        return mvc.perform(get("/api/reports/summary").header("Authorization", bearer(token))
                        .param("from", "2027-01-01T00:00:00Z").param("to", "2028-01-01T00:00:00Z"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    //a manual reservation moved into the past with the wanted status, one cabin each so dates never collide
    private UUID aged(String token, String status, int daysAgo) throws Exception {
        String cabinId = createCabin(token);
        UUID id = UUID.fromString(createReservation(token, cabinId, Instant.now().plus(300, ChronoUnit.DAYS),
                Instant.now().plus(302, ChronoUnit.DAYS)));
        Instant checkOut = Instant.now().minus(daysAgo, ChronoUnit.DAYS);
        jdbc.update("update reservations set status = ?, check_in_at = ?, check_out_at = ? where id = ?", status,
                Timestamp.from(checkOut.minus(2, ChronoUnit.DAYS)), Timestamp.from(checkOut), id);
        return id;
    }

    private Booking publicBooking(int daysAhead) throws Exception {
        String token = registerAndGetToken();
        String slug = publishProperty(token);
        String cabinId = createCabin(token);
        String email = "guest-" + UUID.randomUUID() + "@example.test";
        Instant checkIn = Instant.now().plus(daysAhead, ChronoUnit.DAYS);
        MvcResult created = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(slug, cabinId, email, checkIn, checkIn.plus(2, ChronoUnit.DAYS))))
                .andExpect(status().isCreated()).andReturn();
        String url = readField(created, "guestReservationUrl");
        return new Booking(token, cabinId, UUID.fromString(readField(created, "id")), email,
                url.substring(url.lastIndexOf('/') + 1));
    }

    private void reject(Booking booking) throws Exception {
        mvc.perform(post("/api/reservations/" + booking.reservationId() + "/reject")
                        .header("Authorization", bearer(booking.token())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"no dates\"}"))
                .andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions anonymize(Booking booking) throws Exception {
        return mvc.perform(post("/api/reservations/" + booking.reservationId() + "/anonymize")
                .header("Authorization", bearer(booking.token())));
    }

    private String guestName(UUID id) {
        return jdbc.queryForObject("select guest_name from reservations where id = ?", String.class, id);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }
}
