package com.smartkey.reservation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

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
}
