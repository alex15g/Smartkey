package com.smartkey.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class CancellationPenaltyIntegrationTest extends PaymentFlowSupport {

    @Test
    void thePenaltyIsSetOnACancelledReservationAndShownWithTheSuggestedRefund() throws Exception {
        Stay stay = pricedStay();
        pay(stay, "200.00");
        cancel(stay);

        penalty(stay.token(), stay.reservationId(), "120.00", "late cancellation").andExpect(status().isOk())
                .andExpect(jsonPath("$.cancellationPenaltyAmount").value(120.0))
                .andExpect(jsonPath("$.cancellationPenaltyNote").value("late cancellation"))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/payments/summary")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(jsonPath("$.cancellationPenaltyAmount").value(120.0))
                .andExpect(jsonPath("$.suggestedRefund").value(80.0));

        //the suggestion is informational, the refund can still be any amount up to the paid money
        refund(stay, "200.00").andExpect(status().isOk());
        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/payments/summary")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(jsonPath("$.suggestedRefund").value(0.0));
    }

    @Test
    void anAmountOfZeroClearsThePenaltyAndItsNote() throws Exception {
        Stay stay = pricedStay();
        cancel(stay);
        penalty(stay.token(), stay.reservationId(), "50.00", "fee").andExpect(status().isOk());
        penalty(stay.token(), stay.reservationId(), "0", "ignored").andExpect(status().isOk())
                .andExpect(jsonPath("$.cancellationPenaltyAmount").isEmpty())
                .andExpect(jsonPath("$.cancellationPenaltyNote").isEmpty());
        assertThat(jdbc.queryForObject("select cancellation_penalty_note from reservations where id = ?",
                String.class, UUID.fromString(stay.reservationId()))).isNull();
    }

    @Test
    void thePenaltyNeedsACancelledReservationAndStaysWithinThePrice() throws Exception {
        Stay stay = pricedStay();
        penalty(stay.token(), stay.reservationId(), "10.00", null).andExpect(status().isUnprocessableEntity());
        cancel(stay);
        penalty(stay.token(), stay.reservationId(), stay.total().add(BigDecimal.ONE).toPlainString(), null)
                .andExpect(status().isUnprocessableEntity());
        penalty(stay.token(), stay.reservationId(), "-1", null).andExpect(status().isBadRequest());
        penalty(stay.token(), stay.reservationId(), "1.234", null).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select cancellation_penalty_amount from reservations where id = ?",
                BigDecimal.class, UUID.fromString(stay.reservationId()))).isNull();
        //a penalty equal to the price is allowed
        penalty(stay.token(), stay.reservationId(), stay.total().toPlainString(), null).andExpect(status().isOk());
    }

    @Test
    void thePenaltyStaysInsideTheOwnersReservationsAndIsAudited() throws Exception {
        Stay stay = pricedStay();
        cancel(stay);
        String intruder = createVerifiedOwnerToken();

        penalty(intruder, stay.reservationId(), "10.00", null).andExpect(status().isNotFound());
        penalty(intruder, UUID.randomUUID().toString(), "10.00", null).andExpect(status().isNotFound());
        mvc.perform(put("/api/reservations/" + stay.reservationId() + "/cancellation-penalty")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":10}"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select cancellation_penalty_amount from reservations where id = ?",
                BigDecimal.class, UUID.fromString(stay.reservationId()))).isNull();

        penalty(stay.token(), stay.reservationId(), "40.00", null).andExpect(status().isOk());
        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/history")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(jsonPath("$[?(@.action == 'CANCELLATION_PENALTY_SET')].detail").value("penalty=40.00"));
    }
}
