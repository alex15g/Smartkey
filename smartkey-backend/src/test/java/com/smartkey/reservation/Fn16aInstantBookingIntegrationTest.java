package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.smartkey.device.DeviceTestSupport;

//fn-16a (a13): a cabin can confirm public bookings on creation instead of waiting for the owner
class Fn16aInstantBookingIntegrationTest extends DeviceTestSupport {

    //a configured key keeps the guest message from failing at creation
    @DynamicPropertySource
    static void messagingKey(DynamicPropertyRegistry registry) {
        byte[] key = new byte[32];
        new java.security.SecureRandom().nextBytes(key);
        registry.add("smartkey.messaging.encryption-key", () -> java.util.Base64.getEncoder().encodeToString(key));
    }

    private record Fixture(String token, String slug, String cabinId) {
    }

    @Test
    void cabinsAreNotInstantByDefaultAndBookingsStayPending() throws Exception {
        Fixture fixture = fixture();

        mvc.perform(get("/api/cabins/" + fixture.cabinId()).header("Authorization", "Bearer " + fixture.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.instantBooking").value(false));
        mvc.perform(book(fixture, "pending@example.test", 40, 42, null))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));

        assertThat(count("select count(*) from owner_notifications where owner_id = ?::uuid "
                + "and category = 'RESERVATION_INSTANT_CONFIRMED'", ownerId(fixture))).isZero();
    }

    @Test
    void instantCabinConfirmsThePublicBookingAndNotifiesTheOwnerAndTheGuest() throws Exception {
        Fixture fixture = fixture();
        updateCabin(fixture, fixture.token(), "true").andExpect(status().isOk())
                .andExpect(jsonPath("$.instantBooking").value(true));

        MvcResult created = mvc.perform(book(fixture, "instant@example.test", 40, 42, null))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.guestReservationUrl").isNotEmpty()).andReturn();

        UUID id = UUID.fromString(readField(created, "id"));
        assertThat(jdbc.queryForObject("select status from reservations where id = ?", String.class, id))
                .isEqualTo("CONFIRMED");
        assertThat(count("select count(*) from guest_messages where reservation_id = ?::uuid "
                + "and message_type = 'D2_CONFIRMATION'", id.toString())).isEqualTo(1);
        assertThat(count("select count(*) from guest_messages where reservation_id = ?::uuid "
                + "and message_type = 'D2A_REQUEST_RECEIVED' and status <> 'CANCELLED'", id.toString())).isZero();
        assertThat(count("select count(*) from owner_notifications where owner_id = ?::uuid "
                + "and category = 'RESERVATION_INSTANT_CONFIRMED' and source_id = ?::uuid", ownerId(fixture),
                id.toString())).isEqualTo(1);
        assertThat(count("select count(*) from owner_notifications where owner_id = ?::uuid "
                + "and category = 'RESERVATION_REQUEST'", ownerId(fixture))).isZero();
        //the confirmation does not issue pins, that stays an owner action
        assertThat(count("select count(*) from access_codes where reservation_id = ?::uuid", id.toString())).isZero();
    }

    @Test
    void togglingInstantBookingIsAuditedAndOmittingItKeepsTheSetting() throws Exception {
        Fixture fixture = fixture();

        updateCabin(fixture, fixture.token(), "true").andExpect(status().isOk());
        assertThat(latestAudit(fixture, "CABIN_UPDATED")).isEqualTo("instantBooking false -> true");

        updateCabin(fixture, fixture.token(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.instantBooking").value(true));
        assertThat(latestAudit(fixture, "CABIN_UPDATED")).isEqualTo("no changes");

        updateCabin(fixture, fixture.token(), "false").andExpect(status().isOk())
                .andExpect(jsonPath("$.instantBooking").value(false));
        assertThat(latestAudit(fixture, "CABIN_UPDATED")).isEqualTo("instantBooking true -> false");
    }

    @Test
    void anotherOwnerCannotChangeTheSettingAndNothingIsAudited() throws Exception {
        Fixture fixture = fixture();
        String otherToken = registerAndGetToken();
        publishProperty(otherToken);

        updateCabin(fixture, otherToken, "true").andExpect(status().isNotFound());

        mvc.perform(get("/api/cabins/" + fixture.cabinId()).header("Authorization", "Bearer " + fixture.token()))
                .andExpect(jsonPath("$.instantBooking").value(false));
        assertThat(count("select count(*) from owner_audit_log where owner_id = ?::uuid and action = 'CABIN_UPDATED'",
                ownerId(fixture))).isZero();
    }

    @Test
    void secondBookingOfTheSameDatesIsRefusedAndOnlyOneStaysConfirmed() throws Exception {
        Fixture fixture = fixture();
        updateCabin(fixture, fixture.token(), "true").andExpect(status().isOk());

        mvc.perform(book(fixture, "first@example.test", 50, 52, null)).andExpect(status().isCreated());
        mvc.perform(book(fixture, "second@example.test", 51, 53, null)).andExpect(status().isConflict());

        assertThat(count("select count(*) from reservations where cabin_id = ?::uuid", fixture.cabinId())).isEqualTo(1);
    }

    @Test
    void concurrentBookingsOfTheSameDatesConfirmExactlyOne() throws Exception {
        Fixture fixture = fixture();
        updateCabin(fixture, fixture.token(), "true").andExpect(status().isOk());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Callable<Integer>> calls = List.of(
                    () -> mvc.perform(book(fixture, "race-a@example.test", 60, 62, null)).andReturn()
                            .getResponse().getStatus(),
                    () -> mvc.perform(book(fixture, "race-b@example.test", 60, 62, null)).andReturn()
                            .getResponse().getStatus());
            List<Integer> statuses = new java.util.ArrayList<>();
            for (Future<Integer> future : pool.invokeAll(calls)) {
                statuses.add(future.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdownNow();
        }

        assertThat(count("select count(*) from reservations where cabin_id = ?::uuid and status = 'CONFIRMED'",
                fixture.cabinId())).isEqualTo(1);
    }

    @Test
    void replayWithTheSameIdempotencyKeyReturnsTheSameConfirmedReservation() throws Exception {
        Fixture fixture = fixture();
        updateCabin(fixture, fixture.token(), "true").andExpect(status().isOk());
        String key = "instant-" + UUID.randomUUID();

        MvcResult first = mvc.perform(book(fixture, "replay@example.test", 70, 72, key))
                .andExpect(status().isCreated()).andReturn();
        MvcResult second = mvc.perform(book(fixture, "replay@example.test", 70, 72, key))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("CONFIRMED")).andReturn();

        assertThat(readField(second, "id")).isEqualTo(readField(first, "id"));
        assertThat(count("select count(*) from reservations where cabin_id = ?::uuid", fixture.cabinId())).isEqualTo(1);
    }

    @Test
    void manualOwnerBookingIsNotAffectedByTheSetting() throws Exception {
        Fixture fixture = fixture();
        updateCabin(fixture, fixture.token(), "true").andExpect(status().isOk());

        String id = createReservation(fixture.token(), fixture.cabinId(), Instant.now().plus(80, ChronoUnit.DAYS),
                Instant.now().plus(82, ChronoUnit.DAYS));

        assertThat(count("select count(*) from owner_notifications where owner_id = ?::uuid "
                + "and category = 'RESERVATION_INSTANT_CONFIRMED' and source_id = ?::uuid", ownerId(fixture), id))
                .isZero();
    }

    private Fixture fixture() throws Exception {
        String token = registerAndGetToken();
        return new Fixture(token, publishProperty(token), createCabin(token));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder book(
            Fixture fixture, String email, int fromDays, int toDays, String idempotencyKey) throws Exception {
        String body = publicReservationBody(fixture.slug(), fixture.cabinId(), email,
                Instant.now().plus(fromDays, ChronoUnit.DAYS), Instant.now().plus(toDays, ChronoUnit.DAYS));
        var request = post("/api/public/properties/" + fixture.slug() + "/reservations")
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return request;
    }

    private org.springframework.test.web.servlet.ResultActions updateCabin(Fixture fixture, String token,
                                                                          String instant) throws Exception {
        String flag = instant == null ? "" : ",\"instantBooking\":" + instant;
        return mvc.perform(put("/api/cabins/" + fixture.cabinId()).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"cabana lac\",\"description\":\"langa lac\",\"capacity\":4,"
                        + "\"houseRules\":\"Fara fumat\",\"facilities\":[\"Wi-Fi\"],\"featured\":true" + flag + "}"));
    }

    private String ownerId(Fixture fixture) {
        return jdbc.queryForObject("select p.owner_id::text from cabins c join properties p on p.id = c.property_id "
                + "where c.id = ?", String.class, UUID.fromString(fixture.cabinId()));
    }

    private String latestAudit(Fixture fixture, String action) {
        return jdbc.queryForObject("select detail from owner_audit_log where owner_id = ?::uuid and action = ? "
                + "order by created_at desc, id desc limit 1", String.class, ownerId(fixture), action);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }
}
