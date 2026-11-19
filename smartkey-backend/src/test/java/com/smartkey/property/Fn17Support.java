package com.smartkey.property;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartkey.device.DeviceTestSupport;

//shared helpers for the FN-17a tests: public bookings with a guest link and json bodies
abstract class Fn17Support extends DeviceTestSupport {

    private static final String MESSAGE_KEY = newMessageKey();

    record Booking(String ownerToken, String slug, String cabinId, UUID reservationId, String linkToken) {
    }

    //the guest link is encrypted, so the booking needs a key; the tests send many guest requests per minute
    @DynamicPropertySource
    static void fn17Properties(DynamicPropertyRegistry registry) {
        registry.add("smartkey.messaging.encryption-key", () -> MESSAGE_KEY);
        registry.add("smartkey.messaging.encryption-key-id", () -> "test-runtime-key");
        registry.add("smartkey.rate-limit.guest-link-stay-request-per-ip", () -> "1000");
        registry.add("smartkey.rate-limit.booking-per-ip", () -> "1000");
        registry.add("smartkey.rate-limit.booking-per-cabin", () -> "1000");
    }

    private static String newMessageKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    //a public request starts as PENDING; the status is then set directly to reach the other states
    protected Booking booking(String status) throws Exception {
        String token = registerAndGetToken();
        String slug = publishProperty(token);
        String cabinId = createCabin(token);
        return bookingFor(token, slug, cabinId, status);
    }

    protected Booking bookingFor(String token, String slug, String cabinId, String status) throws Exception {
        Instant checkIn = Instant.now().plus(5, ChronoUnit.DAYS);
        MvcResult created = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(slug, cabinId, "guest-" + UUID.randomUUID() + "@example.test",
                                checkIn, checkIn.plus(2, ChronoUnit.DAYS))))
                .andExpect(status().isCreated()).andReturn();
        String url = readField(created, "guestReservationUrl");
        UUID id = UUID.fromString(readField(created, "id"));
        if (!"PENDING".equals(status)) {
            jdbc.update("update reservations set status = ? where id = ?", status, id);
        }
        return new Booking(token, slug, cabinId, id, url.substring(url.lastIndexOf('/') + 1));
    }

    protected String bearer(String token) {
        return "Bearer " + token;
    }

    protected JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    protected int auditCount(String action) {
        return jdbc.queryForObject("select count(*) from owner_audit_log where action = ?", Integer.class, action);
    }
}
