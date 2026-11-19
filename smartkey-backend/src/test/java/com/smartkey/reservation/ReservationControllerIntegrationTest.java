package com.smartkey.reservation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.test.web.servlet.MockMvc;

import com.smartkey.support.PostgresTestBase;

@AutoConfigureMockMvc
class ReservationControllerIntegrationTest extends PostgresTestBase {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void createsReservationAndReturns201() throws Exception {
        PublicCabinFixture cabin = publicCabin();

        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(body(cabin.slug(), cabin.id(), "2027-02-01T13:00:00Z", "2027-02-03T09:00:00Z")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void overlapReturns409ProblemDetail() throws Exception {
        PublicCabinFixture cabin = publicCabin();
        String first = body(cabin.slug(), cabin.id(), "2027-03-01T13:00:00Z", "2027-03-03T09:00:00Z");
        String second = body(cabin.slug(), cabin.id(), "2027-03-02T13:00:00Z", "2027-03-04T09:00:00Z");

        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(first))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(second))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("conflict"));
    }

    @Test
    void invalidBodyReturns400() throws Exception {
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sameIdempotencyKeyAndRequestReturnsTheCreatedReservation() throws Exception {
        PublicCabinFixture cabin = publicCabin();
        String key = UUID.randomUUID().toString();
        String request = body(cabin.slug(), cabin.id(), "2027-04-01T12:00:00Z", "2027-04-03T08:00:00Z");

        MvcResult first = mvc.perform(post("/api/reservations").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn();
        MvcResult replay = mvc.perform(post("/api/reservations").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn();

        org.assertj.core.api.Assertions.assertThat(id(first)).isEqualTo(id(replay));
    }

    @Test
    void manualReservationReplayedWithSameIdempotencyKeyDoesNotCreateDuplicate() throws Exception {
        PublicCabinFixture cabin = publicCabin();
        String key = UUID.randomUUID().toString();
        String request = """
                {"cabinId":"%s","guestName":"Manual guest","guestEmail":"manual@example.test",
                 "guestCount":2,"checkIn":"2027-05-01T12:00:00Z","checkOut":"2027-05-03T08:00:00Z"}
                """.formatted(cabin.id());

        MvcResult first = mvc.perform(post("/api/reservations/manual").header("Authorization", "Bearer " + cabin.ownerToken())
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.source").value("MANUAL")).andReturn();
        MvcResult replay = mvc.perform(post("/api/reservations/manual").header("Authorization", "Bearer " + cabin.ownerToken())
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn();

        org.assertj.core.api.Assertions.assertThat(id(first)).isEqualTo(id(replay));
    }

    @Test
    void sameIdempotencyKeyWithDifferentRequestReturnsConflict() throws Exception {
        PublicCabinFixture cabin = publicCabin();
        String key = UUID.randomUUID().toString();
        mvc.perform(post("/api/reservations").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(cabin.slug(), cabin.id(), "2027-04-05T12:00:00Z", "2027-04-07T08:00:00Z")))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/reservations").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(cabin.slug(), cabin.id(), "2027-04-10T12:00:00Z", "2027-04-12T08:00:00Z")))
                .andExpect(status().isConflict());
    }

    @Test
    void concurrentRequestsWithSameIdempotencyKeyCreateOneReservation() throws Exception {
        PublicCabinFixture cabin = publicCabin();
        String key = UUID.randomUUID().toString();
        String request = body(cabin.slug(), cabin.id(), "2027-04-15T12:00:00Z", "2027-04-17T08:00:00Z");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<String> first = executor.submit(() -> createAtStart(key, request, ready, start));
            Future<String> second = executor.submit(() -> createAtStart(key, request, ready, start));
            ready.await();
            start.countDown();
            org.assertj.core.api.Assertions.assertThat(first.get(30, java.util.concurrent.TimeUnit.SECONDS))
                    .isEqualTo(second.get(30, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test
    void unknownReservationReturns404ForAuthenticatedOwner() throws Exception {
        String accessToken = createVerifiedOwnerToken();

        mvc.perform(get("/api/reservations/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound());
    }

    private String body(String slug, UUID cabinId, String in, String out) {
        return """
                {"propertySlug":"%s","cabinId":"%s","guestName":"ion popescu","guestEmail":"ion@example.com",
                 "guestCount":2,"checkIn":"%s","checkOut":"%s","paymentMethod":"CASH",
                 "termsVersion":"terms-1","cancellationPolicyVersion":"cancel-1",
                 "termsAccepted":true,"cancellationPolicyAccepted":true,"privacyAccepted":true}
                """.formatted(slug, cabinId, in, out);
    }

    private record PublicCabinFixture(String slug, UUID id, String ownerToken) { }

    private PublicCabinFixture publicCabin() throws Exception {
        String token = createVerifiedOwnerToken();
        MvcResult current = mvc.perform(get("/api/properties/me/public-profile").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        String slug = objectMapper.readTree(current.getResponse().getContentAsString()).get("slug").asText();
        String profile = """
                {"slug":"%s","name":"Test property","description":"Public test stay","location":"Brasov",
                 "publicEmail":"host@example.test","publicPhone":"","publicVisible":true,
                 "checkInTime":"15:00:00","checkOutTime":"11:00:00","timezone":"Europe/Bucharest",
                 "currency":"EUR","termsVersion":"terms-1","termsText":"Terms",
                 "cancellationPolicyVersion":"cancel-1","cancellationPolicy":"Cancellation policy",
                 "guestCancellationEnabled":true,"cancellationDeadlineHours":24,"paymentMethods":[
                   {"method":"CASH","enabled":true,"instructions":"Pay at property"},
                   {"method":"BANK_TRANSFER","enabled":false,"instructions":""},
                   {"method":"REVOLUT","enabled":false,"instructions":""}]}
                """.formatted(slug);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/properties/me/public-profile")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(profile))
                .andExpect(status().isOk());
        MvcResult created = mvc.perform(post("/api/cabins").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Cabin\",\"description\":\"A cabin\",\"capacity\":4,"
                                + "\"houseRules\":\"\",\"facilities\":[\"Wi-Fi\"],\"featured\":true}"))
                .andExpect(status().isCreated()).andReturn();
        UUID id = UUID.fromString(objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText());
        return new PublicCabinFixture(slug, id, token);
    }

    private String createAtStart(String key, String body, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        MvcResult result = mvc.perform(post("/api/reservations").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn();
        org.assertj.core.api.Assertions.assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return id(result);
    }

    private String id(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }
}
