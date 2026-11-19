package com.smartkey.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

class PaymentRefundIntegrationTest extends PaymentFlowSupport {

    @Test
    void refundLowersTheNetPaidAmountAndRecomputesTheStatus() throws Exception {
        Stay stay = pricedStay();
        terms(stay, "100.00", "null", "null").andExpect(status().isOk());
        pay(stay, stay.total().toPlainString());
        assertThat(paymentStatus(stay)).isEqualTo("PAID");

        refund(stay, "10.00").andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(10.0))
                .andExpect(jsonPath("$.method").value("BANK_TRANSFER"));
        assertThat(paymentStatus(stay)).isEqualTo("DEPOSIT_PAID");

        BigDecimal rest = stay.total().subtract(new BigDecimal("10.00")).subtract(new BigDecimal("50.00"));
        refund(stay, rest.toPlainString()).andExpect(status().isOk());
        assertThat(paymentStatus(stay)).isEqualTo("PARTIAL");
        refund(stay, "50.00").andExpect(status().isOk());
        assertThat(paymentStatus(stay)).isEqualTo("NOT_RECORDED");

        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/payments/summary")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paidTotal").value(stay.total().doubleValue()))
                .andExpect(jsonPath("$.refundedTotal").value(stay.total().doubleValue()))
                .andExpect(jsonPath("$.netPaid").value(0.0))
                .andExpect(jsonPath("$.balanceDue").value(stay.total().doubleValue()));
        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/refunds")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void aRefundCannotBeGreaterThanTheNetPaidAmount() throws Exception {
        Stay stay = pricedStay();
        refund(stay, "10.00").andExpect(status().isUnprocessableEntity());
        pay(stay, "100.00");
        refund(stay, "100.01").andExpect(status().isUnprocessableEntity());
        refund(stay, "60.00").andExpect(status().isOk());
        //only 40.00 is still held
        refund(stay, "40.01").andExpect(status().isUnprocessableEntity());
        refund(stay, "40.00").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from reservation_refunds where reservation_id = ?",
                Integer.class, UUID.fromString(stay.reservationId()))).isEqualTo(2);
    }

    @Test
    void invalidRefundsAreRejected() throws Exception {
        Stay stay = pricedStay();
        pay(stay, "100.00");
        refund(stay, "0").andExpect(status().isBadRequest());
        refund(stay, "-5").andExpect(status().isBadRequest());
        refund(stay, "1.234").andExpect(status().isBadRequest());
        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/refunds")
                        .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5,\"method\":\"CASH\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void refundsWorkOnACancelledReservationAndPaymentsStayAllowed() throws Exception {
        Stay stay = pricedStay();
        pay(stay, "100.00");
        cancel(stay);
        refund(stay, "30.00").andExpect(status().isOk());
        pay(stay, "10.00");
        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/payments/summary")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(jsonPath("$.netPaid").value(80.0));
    }

    @Test
    void refundsStayInsideTheOwnersReservationsAndNeedAuthentication() throws Exception {
        Stay stay = pricedStay();
        pay(stay, "100.00");
        String intruder = createVerifiedOwnerToken();

        refund(intruder, stay.reservationId(), "10.00").andExpect(status().isNotFound());
        refund(intruder, UUID.randomUUID().toString(), "10.00").andExpect(status().isNotFound());
        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/refunds")
                        .header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/payments/summary")
                        .header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/refunds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10,\"method\":\"CASH\",\"refundedAt\":\"2027-03-05T10:00:00Z\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from reservation_refunds where reservation_id = ?",
                Integer.class, UUID.fromString(stay.reservationId()))).isZero();
    }

    @Test
    void theRefundIsAuditedAndShownInTheReservationHistory() throws Exception {
        Stay stay = pricedStay();
        pay(stay, "100.00");
        refund(stay, "25.00").andExpect(status().isOk());

        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/history")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.action == 'PAYMENT_REFUNDED')].detail").value("25.00 BANK_TRANSFER"));
    }

    @Test
    void thePriceCannotDropBelowTheNetPaidAmountAndRefundsFreeTheMargin() throws Exception {
        Stay stay = pricedStay();
        pay(stay, stay.total().toPlainString());
        String lower = "{\"totalPrice\":" + stay.total().subtract(new BigDecimal("10.00")).toPlainString() + "}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/reservations/" + stay.reservationId() + "/payments/price")
                        .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                        .content(lower))
                .andExpect(status().isUnprocessableEntity());
        refund(stay, "20.00").andExpect(status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/reservations/" + stay.reservationId() + "/payments/price")
                        .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                        .content(lower))
                .andExpect(status().isOk());
    }

    @Test
    void theReportCountsTheMoneyStillHeld() throws Exception {
        Stay stay = pricedStay();
        pay(stay, "150.00");
        refund(stay, "60.00").andExpect(status().isOk());
        Instant now = Instant.now();

        MvcResult report = mvc.perform(get("/api/reports/summary").header("Authorization", "Bearer " + stay.token())
                        .param("from", now.minusSeconds(86400).toString()).param("to", now.plusSeconds(86400).toString()))
                .andExpect(status().isOk()).andReturn();
        assertThat(objectMapper.readTree(report.getResponse().getContentAsString())
                .get("byCurrency").get(0).get("collected").decimalValue()).isEqualByComparingTo("90.00");
    }
}
