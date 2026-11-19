package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.smartkey.device.DeviceTestSupport;

class ReservationHistoryIntegrationTest extends DeviceTestSupport {

    private static final String PRICING = """
            {"currency":"RON","baseNightPrice":200,"weekendNightPrice":250,"cleaningFee":100,
             "extraGuestFee":30,"includedGuests":2,"minNights":1,"longStayNights":5,
             "longStayDiscountPercent":10}
            """;
    private static final Instant CHECK_IN = Instant.parse("2027-03-09T13:00:00Z");
    private static final Instant CHECK_OUT = Instant.parse("2027-03-11T09:00:00Z");

    @Test
    void historyHoldsOnlyTheEntriesOfThatReservationAndItsPaymentsNewestFirst() throws Exception {
        String token = createVerifiedOwnerToken();
        String cabinId = pricedCabin(token);
        String reservationId = createReservation(token, cabinId, CHECK_IN, CHECK_OUT);
        String otherCabinId = pricedCabin(token);
        String otherId = createReservation(token, otherCabinId, CHECK_IN, CHECK_OUT);

        pay(token, reservationId, "50.00");
        pay(token, otherId, "10.00");
        mvc.perform(put("/api/reservations/" + reservationId + "/payments/price")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"totalPrice\":900.00}"))
                .andExpect(status().isOk());

        MvcResult history = mvc.perform(get("/api/reservations/" + reservationId + "/history")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("RESERVATION_PRICE_CHANGED"))
                .andExpect(jsonPath("$[0].detail").value(org.hamcrest.Matchers.containsString("-> 900.00 RON")))
                .andReturn();
        List<String> actions = actions(history);
        assertThat(actions).contains("RESERVATION_CREATED", "PAYMENT_RECORDED", "RESERVATION_PRICE_CHANGED");
        assertThat(actions.stream().filter("PAYMENT_RECORDED"::equals)).hasSize(1);

        //the other reservation of the same owner shows only its own payment
        MvcResult other = mvc.perform(get("/api/reservations/" + otherId + "/history")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        assertThat(actions(other)).doesNotContain("RESERVATION_PRICE_CHANGED")
                .filteredOn("PAYMENT_RECORDED"::equals).hasSize(1);
    }

    @Test
    void historyRespectsTheLimitAndNeverContainsGuestSecrets() throws Exception {
        String token = createVerifiedOwnerToken();
        String reservationId = createReservation(token, pricedCabin(token), CHECK_IN, CHECK_OUT);
        pay(token, reservationId, "20.00");

        mvc.perform(get("/api/reservations/" + reservationId + "/history").param("limit", "1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        MvcResult all = mvc.perform(get("/api/reservations/" + reservationId + "/history")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        assertThat(all.getResponse().getContentAsString()).doesNotContain("guestEmail").doesNotContain("password");
    }

    @Test
    void historyOfAnotherOwnersReservationIsNotFoundAndNeedsAuthentication() throws Exception {
        String token = createVerifiedOwnerToken();
        String reservationId = createReservation(token, pricedCabin(token), CHECK_IN, CHECK_OUT);
        String intruder = createVerifiedOwnerToken();

        mvc.perform(get("/api/reservations/" + reservationId + "/history")
                        .header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/reservations/" + UUID.randomUUID() + "/history")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/reservations/" + reservationId + "/history")).andExpect(status().isUnauthorized());
    }

    private List<String> actions(MvcResult result) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(result.getResponse().getContentAsString())
                .findValuesAsText("action");
    }

    private String pricedCabin(String token) throws Exception {
        String cabinId = createCabin(token);
        mvc.perform(put("/api/cabins/" + cabinId + "/pricing").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(PRICING))
                .andExpect(status().isOk());
        return cabinId;
    }

    private void pay(String token, String reservationId, String amount) throws Exception {
        mvc.perform(post("/api/reservations/" + reservationId + "/payments")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":" + amount + ",\"method\":\"CASH\",\"receivedAt\":\"2027-03-01T10:00:00Z\"}"))
                .andExpect(status().isOk());
    }
}
