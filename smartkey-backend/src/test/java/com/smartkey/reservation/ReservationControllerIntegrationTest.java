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

import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.service.CabinService;
import com.smartkey.support.PostgresTestBase;

@AutoConfigureMockMvc
class ReservationControllerIntegrationTest extends PostgresTestBase {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private CabinService cabinService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void createsReservationAndReturns201() throws Exception {
        Cabin cabin = cabinService.create("cabin " + UUID.randomUUID(), null, 4);

        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(body(cabin.getId(), "2027-02-01T14:00:00Z", "2027-02-03T11:00:00Z")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void overlapReturns409ProblemDetail() throws Exception {
        Cabin cabin = cabinService.create("cabin " + UUID.randomUUID(), null, 4);
        String first = body(cabin.getId(), "2027-03-01T14:00:00Z", "2027-03-03T11:00:00Z");
        String second = body(cabin.getId(), "2027-03-02T14:00:00Z", "2027-03-04T11:00:00Z");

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
        Cabin cabin = cabinService.create("idempotent " + UUID.randomUUID(), null, 4);
        String key = UUID.randomUUID().toString();
        String request = body(cabin.getId(), "2027-04-01T14:00:00Z", "2027-04-03T11:00:00Z");

        MvcResult first = mvc.perform(post("/api/reservations").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn();
        MvcResult replay = mvc.perform(post("/api/reservations").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn();

        org.assertj.core.api.Assertions.assertThat(id(first)).isEqualTo(id(replay));
    }

    @Test
    void sameIdempotencyKeyWithDifferentRequestReturnsConflict() throws Exception {
        Cabin cabin = cabinService.create("idempotent " + UUID.randomUUID(), null, 4);
        String key = UUID.randomUUID().toString();
        mvc.perform(post("/api/reservations").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(cabin.getId(), "2027-04-05T14:00:00Z", "2027-04-07T11:00:00Z")))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/reservations").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(cabin.getId(), "2027-04-10T14:00:00Z", "2027-04-12T11:00:00Z")))
                .andExpect(status().isConflict());
    }

    @Test
    void concurrentRequestsWithSameIdempotencyKeyCreateOneReservation() throws Exception {
        Cabin cabin = cabinService.create("idempotent " + UUID.randomUUID(), null, 4);
        String key = UUID.randomUUID().toString();
        String request = body(cabin.getId(), "2027-04-15T14:00:00Z", "2027-04-17T11:00:00Z");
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
        MvcResult registration = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"a-very-strong-test-password","propertyName":"Test property"}
                                """.formatted("owner-" + UUID.randomUUID() + "@example.com")))
                .andExpect(status().isCreated()).andReturn();
        JsonNode payload = objectMapper.readTree(registration.getResponse().getContentAsString());
        String accessToken = payload.get("accessToken").asText();

        mvc.perform(get("/api/reservations/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound());
    }

    private String body(UUID cabinId, String in, String out) {
        return """
                {"cabinId":"%s","guestName":"ion popescu","guestEmail":"ion@example.com",
                 "guestCount":2,"checkIn":"%s","checkOut":"%s"}
                """.formatted(cabinId, in, out);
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
