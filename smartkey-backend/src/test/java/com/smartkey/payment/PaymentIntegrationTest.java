package com.smartkey.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;

class PaymentIntegrationTest extends DeviceTestSupport {

    private static final String PRICING = """
            {"currency":"RON","baseNightPrice":200,"weekendNightPrice":250,"cleaningFee":100,
             "extraGuestFee":30,"includedGuests":2,"minNights":1,"longStayNights":5,
             "longStayDiscountPercent":10}
            """;
    private static final Instant CHECK_IN = Instant.parse("2027-03-09T13:00:00Z");
    private static final Instant CHECK_OUT = Instant.parse("2027-03-11T09:00:00Z");

    private record Stay(String token, String reservationId, BigDecimal total) {
    }

    @Test
    void partialThenFinalPaymentMovesTheReservationToPaid() throws Exception {
        Stay stay = pricedStay();
        BigDecimal half = stay.total().divide(BigDecimal.valueOf(2));

        pay(stay.token(), stay.reservationId(), half.toPlainString(), "CASH")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.method").value("CASH"))
                .andExpect(jsonPath("$.reservationId").value(stay.reservationId()));
        assertThat(paymentStatus(stay)).isEqualTo("PARTIAL");

        pay(stay.token(), stay.reservationId(), stay.total().subtract(half).toPlainString(), "BANK_TRANSFER")
                .andExpect(status().isOk());

        assertThat(paymentStatus(stay)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("select sum(amount) from reservation_payments where reservation_id = ?",
                BigDecimal.class, UUID.fromString(stay.reservationId()))).isEqualByComparingTo(stay.total());
        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/payments")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void paymentAboveTheOutstandingBalanceIsRejectedAndNothingIsStored() throws Exception {
        Stay stay = pricedStay();
        pay(stay.token(), stay.reservationId(), stay.total().subtract(BigDecimal.ONE).toPlainString(), "CASH")
                .andExpect(status().isOk());

        pay(stay.token(), stay.reservationId(), "1.01", "CASH").andExpect(status().isUnprocessableEntity());
        pay(stay.token(), stay.reservationId(), "1.00", "CASH").andExpect(status().isOk());
        pay(stay.token(), stay.reservationId(), "0.01", "CASH").andExpect(status().isUnprocessableEntity());

        assertThat(paymentCount(stay.reservationId())).isEqualTo(2);
        assertThat(paymentStatus(stay)).isEqualTo("PAID");
    }

    @Test
    void invalidAmountsAndIncompleteRequestsAreRejected() throws Exception {
        Stay stay = pricedStay();

        pay(stay.token(), stay.reservationId(), "0", "CASH").andExpect(status().isBadRequest());
        pay(stay.token(), stay.reservationId(), "-10", "CASH").andExpect(status().isBadRequest());
        pay(stay.token(), stay.reservationId(), "10", "CARD").andExpect(status().isBadRequest());
        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/payments")
                        .header("Authorization", "Bearer " + stay.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":10,\"method\":\"CASH\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/payments")
                        .header("Authorization", "Bearer " + stay.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10,\"method\":\"CASH\",\"receivedAt\":\"2027-03-01T10:00:00Z\",\"note\":\""
                                + "x".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest());

        assertThat(paymentCount(stay.reservationId())).isZero();
        assertThat(paymentStatus(stay)).isEqualTo("NOT_RECORDED");
    }

    @Test
    void unknownReservationAndReservationWithoutPriceCannotBePaid() throws Exception {
        String token = createVerifiedOwnerToken();
        pay(token, UUID.randomUUID().toString(), "10", "CASH").andExpect(status().isNotFound());
        mvc.perform(get("/api/reservations/" + UUID.randomUUID() + "/payments").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());

        String unpricedCabin = createCabin(token);
        String unpriced = createReservation(token, unpricedCabin, CHECK_IN, CHECK_OUT);
        pay(token, unpriced, "10", "CASH").andExpect(status().isUnprocessableEntity());
        assertThat(paymentCount(unpriced)).isZero();
    }

    @Test
    void paymentsRequireAuthenticationAndStayInsideTheOwnersReservations() throws Exception {
        Stay stay = pricedStay();
        pay(stay.token(), stay.reservationId(), "10", "CASH").andExpect(status().isOk());
        String intruder = createVerifiedOwnerToken();

        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/payments"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/payments")
                        .contentType(MediaType.APPLICATION_JSON).content(body("10", "CASH")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/payments")
                        .header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        pay(intruder, stay.reservationId(), "10", "CASH").andExpect(status().isNotFound());

        assertThat(paymentCount(stay.reservationId())).isEqualTo(1);
    }

    @Test
    void rejectedRequestCannotReceiveAPaymentButACancelledStayCan() throws Exception {
        String token = createVerifiedOwnerToken();
        String slug = publishProperty(token);
        String cabinId = pricedCabin(token);
        MvcResult booked = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(slug, cabinId, "guest@example.test", CHECK_IN, CHECK_OUT)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING")).andReturn();
        String requestId = readField(booked, "id");
        mvc.perform(post("/api/reservations/" + requestId + "/reject").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"dates not available\"}"))
                .andExpect(status().isOk());

        pay(token, requestId, "10", "CASH").andExpect(status().isUnprocessableEntity());
        assertThat(paymentCount(requestId)).isZero();

        //a cancelled stay can still keep a non refundable deposit
        String cancelled = createReservation(token, cabinId, CHECK_IN.plusSeconds(30L * 24 * 3600),
                CHECK_OUT.plusSeconds(30L * 24 * 3600));
        mvc.perform(post("/api/reservations/" + cancelled + "/cancel").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        pay(token, cancelled, "10", "CASH").andExpect(status().isOk());
    }

    @Test
    void recordedPaymentIsAuditedWithoutTheNote() throws Exception {
        Stay stay = pricedStay();
        MvcResult created = mvc.perform(post("/api/reservations/" + stay.reservationId() + "/payments")
                        .header("Authorization", "Bearer " + stay.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":25.50,\"method\":\"REVOLUT\",\"receivedAt\":\"2027-03-01T10:00:00Z\","
                                + "\"note\":\"  private guest note  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.note").value("private guest note")).andReturn();
        UUID paymentId = UUID.fromString(readField(created, "id"));

        assertThat(jdbc.queryForObject("select note from reservation_payments where id = ?", String.class, paymentId))
                .isEqualTo("private guest note");
        assertThat(jdbc.queryForObject("select detail from owner_audit_log where entity_id = ? and action = 'PAYMENT_RECORDED'",
                String.class, paymentId)).isEqualTo("25.50 REVOLUT");
    }

    private Stay pricedStay() throws Exception {
        String token = createVerifiedOwnerToken();
        String cabinId = pricedCabin(token);
        String reservationId = createReservation(token, cabinId, CHECK_IN, CHECK_OUT);
        MvcResult reservation = mvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        BigDecimal total = new BigDecimal(readField(reservation, "totalPrice"));
        assertThat(total).isPositive();
        return new Stay(token, reservationId, total);
    }

    private String pricedCabin(String token) throws Exception {
        String cabinId = createCabin(token);
        mvc.perform(put("/api/cabins/" + cabinId + "/pricing").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(PRICING))
                .andExpect(status().isOk());
        return cabinId;
    }

    private ResultActions pay(String token, String reservationId, String amount, String method) throws Exception {
        return mvc.perform(post("/api/reservations/" + reservationId + "/payments")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body(amount, method)));
    }

    private String body(String amount, String method) {
        return "{\"amount\":" + amount + ",\"method\":\"" + method + "\",\"receivedAt\":\"2027-03-01T10:00:00Z\"}";
    }

    private String paymentStatus(Stay stay) throws Exception {
        MvcResult reservation = mvc.perform(get("/api/reservations/" + stay.reservationId())
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk()).andReturn();
        return readField(reservation, "paymentStatus");
    }

    private int paymentCount(String reservationId) {
        return jdbc.queryForObject("select count(*) from reservation_payments where reservation_id = ?",
                Integer.class, UUID.fromString(reservationId));
    }
}
