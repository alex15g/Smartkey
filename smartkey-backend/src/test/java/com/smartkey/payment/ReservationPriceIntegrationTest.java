package com.smartkey.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;

class ReservationPriceIntegrationTest extends DeviceTestSupport {

    private static final String PRICING = """
            {"currency":"RON","baseNightPrice":200,"weekendNightPrice":250,"cleaningFee":100,
             "extraGuestFee":30,"includedGuests":2,"minNights":1,"longStayNights":5,
             "longStayDiscountPercent":10}
            """;
    private static final Instant CHECK_IN = Instant.parse("2027-03-09T13:00:00Z");
    private static final Instant CHECK_OUT = Instant.parse("2027-03-11T09:00:00Z");
    private static final String ACTION = "RESERVATION_PRICE_CHANGED";

    private record Stay(String token, String reservationId, BigDecimal total) {
    }

    @Test
    void priceChangeIsAuditedWithOldAndNewPriceAndKeepsTheCurrency() throws Exception {
        Stay stay = pricedStay();
        price(stay, "300.00", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPrice").value(300.0))
                .andExpect(jsonPath("$.currency").value("RON"))
                .andExpect(jsonPath("$.priceManuallySet").value(true));

        List<String> details = auditDetails(stay.reservationId());
        assertThat(details).hasSize(1);
        assertThat(details.get(0)).contains("price=" + stay.total().toPlainString() + " RON -> 300.00 RON")
                .contains("source=MANUAL");
    }

    @Test
    void paymentStatusIsRecalculatedAgainstTheNewTotal() throws Exception {
        Stay stay = pricedStay();
        terms(stay, "100.00").andExpect(status().isOk());
        pay(stay, "100.00");
        assertThat(paymentStatus(stay)).isEqualTo("DEPOSIT_PAID");

        price(stay, "100.00", null).andExpect(status().isOk()).andExpect(jsonPath("$.paymentStatus").value("PAID"));
        price(stay, "400.00", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("DEPOSIT_PAID"));
        terms(stay, "0").andExpect(status().isOk());
        assertThat(paymentStatus(stay)).isEqualTo("PARTIAL");
    }

    @Test
    void aPriceBelowThePaidAmountOrTheDepositIsRejectedAndNothingChanges() throws Exception {
        Stay stay = pricedStay();
        terms(stay, "150.00").andExpect(status().isOk());
        pay(stay, "100.00");

        price(stay, "99.99", null).andExpect(status().isUnprocessableEntity());
        price(stay, "149.99", null).andExpect(status().isUnprocessableEntity());
        assertThat(storedTotal(stay)).isEqualByComparingTo(stay.total());
        assertThat(jdbc.queryForObject("select price_manually_set from reservations where id = ?", Boolean.class,
                UUID.fromString(stay.reservationId()))).isFalse();
        assertThat(auditDetails(stay.reservationId())).isEmpty();
        //the deposit equal to the new total is allowed
        price(stay, "150.00", null).andExpect(status().isOk());
    }

    @Test
    void aReservationWithoutAPriceNeedsACurrencyAndKeepsItAfterwards() throws Exception {
        String token = createVerifiedOwnerToken();
        String unpriced = createReservation(token, createCabin(token), CHECK_IN, CHECK_OUT);
        Stay stay = new Stay(token, unpriced, null);

        price(stay, "500.00", null).andExpect(status().isUnprocessableEntity());
        price(stay, "500.00", "ron").andExpect(status().isBadRequest());
        price(stay, "500.00", "RON").andExpect(status().isOk()).andExpect(jsonPath("$.currency").value("RON"));
        assertThat(auditDetails(unpriced).get(0)).contains("price=none -> 500.00 RON");

        price(stay, "450.00", "EUR").andExpect(status().isUnprocessableEntity());
        price(stay, "450.00", null).andExpect(status().isOk());
    }

    @Test
    void invalidValuesAndRejectedReservationsAreRefused() throws Exception {
        Stay stay = pricedStay();
        price(stay, "0", null).andExpect(status().isBadRequest());
        price(stay, "-5", null).andExpect(status().isBadRequest());
        price(stay, "10.123", null).andExpect(status().isBadRequest());
        mvc.perform(put("/api/reservations/" + stay.reservationId() + "/payments/price")
                        .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        String slug = publishProperty(stay.token());
        String cabinId = createPricedCabin(stay.token());
        MvcResult booked = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(slug, cabinId, "guest@example.test", CHECK_IN, CHECK_OUT)))
                .andExpect(status().isCreated()).andReturn();
        String requestId = readField(booked, "id");
        mvc.perform(post("/api/reservations/" + requestId + "/reject")
                        .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"dates not available\"}"))
                .andExpect(status().isOk());
        price(new Stay(stay.token(), requestId, null), "100.00", null).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void thePriceStaysInsideTheOwnersReservationsAndNeedsAuthentication() throws Exception {
        Stay stay = pricedStay();
        String intruder = createVerifiedOwnerToken();

        price(new Stay(intruder, stay.reservationId(), null), "10.00", null).andExpect(status().isNotFound());
        price(new Stay(intruder, UUID.randomUUID().toString(), null), "10.00", null)
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/reservations/" + stay.reservationId() + "/payments/price")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"totalPrice\":10}"))
                .andExpect(status().isUnauthorized());
        assertThat(storedTotal(stay)).isEqualByComparingTo(stay.total());
        assertThat(auditDetails(stay.reservationId())).isEmpty();
    }

    @Test
    void aStayChangeKeepsAManualPriceButRecomputesAnAutomaticOne() throws Exception {
        Stay manual = pricedStay();
        price(manual, "777.00", null).andExpect(status().isOk());
        updateStay(manual, CHECK_OUT.minusSeconds(86400 * 2L + 3600), CHECK_OUT.plusSeconds(86400))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalPrice").value(777.0));
        assertThat(auditDetails(manual.reservationId())).hasSize(1);

        Stay automatic = pricedStay();
        updateStay(automatic, CHECK_IN, CHECK_OUT.plusSeconds(86400 * 2L)).andExpect(status().isOk())
                .andExpect(jsonPath("$.priceManuallySet").value(false));
        assertThat(storedTotal(automatic)).isNotEqualByComparingTo(automatic.total());
        assertThat(auditDetails(automatic.reservationId()).get(0)).contains("source=AUTOMATIC")
                .contains("price=" + automatic.total().toPlainString() + " RON -> ");
    }

    @Test
    void aStayChangeThatDropsTheAutomaticPriceBelowTheDepositIsRejected() throws Exception {
        Stay stay = pricedStay();
        terms(stay, stay.total().toPlainString()).andExpect(status().isOk());

        updateStay(stay, CHECK_IN, CHECK_OUT.minusSeconds(86400)).andExpect(status().isUnprocessableEntity());
        assertThat(storedTotal(stay)).isEqualByComparingTo(stay.total());
        assertThat(jdbc.queryForObject("select check_out_at from reservations where id = ?", java.sql.Timestamp.class,
                UUID.fromString(stay.reservationId())).toInstant()).isEqualTo(CHECK_OUT);
        assertThat(auditDetails(stay.reservationId())).isEmpty();
    }

    private BigDecimal storedTotal(Stay stay) {
        return jdbc.queryForObject("select total_price from reservations where id = ?", BigDecimal.class,
                UUID.fromString(stay.reservationId()));
    }

    private List<String> auditDetails(String reservationId) {
        return jdbc.queryForList("select detail from owner_audit_log where action = ? and entity_id = ? "
                + "order by created_at desc", String.class, ACTION, UUID.fromString(reservationId));
    }

    private Stay pricedStay() throws Exception {
        String token = createVerifiedOwnerToken();
        String reservationId = createReservation(token, createPricedCabin(token), CHECK_IN, CHECK_OUT);
        BigDecimal total = jdbc.queryForObject("select total_price from reservations where id = ?",
                BigDecimal.class, UUID.fromString(reservationId));
        assertThat(total).isGreaterThan(new BigDecimal("200"));
        return new Stay(token, reservationId, total);
    }

    private String createPricedCabin(String token) throws Exception {
        String cabinId = createCabin(token);
        mvc.perform(put("/api/cabins/" + cabinId + "/pricing").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(PRICING))
                .andExpect(status().isOk());
        return cabinId;
    }

    private ResultActions price(Stay stay, String total, String currency) throws Exception {
        String body = "{\"totalPrice\":" + total + (currency == null ? "" : ",\"currency\":\"" + currency + "\"") + "}";
        return mvc.perform(put("/api/reservations/" + stay.reservationId() + "/payments/price")
                .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions terms(Stay stay, String deposit) throws Exception {
        return mvc.perform(put("/api/reservations/" + stay.reservationId() + "/payments/terms")
                .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"depositAmount\":" + deposit + "}"));
    }

    private ResultActions updateStay(Stay stay, Instant checkIn, Instant checkOut) throws Exception {
        return mvc.perform(put("/api/reservations/" + stay.reservationId())
                .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"guestName\":\"Ana Pop\",\"guestEmail\":\"ana@example.test\",\"guestCount\":1,"
                        + "\"checkIn\":\"" + checkIn + "\",\"checkOut\":\"" + checkOut + "\"}"));
    }

    private void pay(Stay stay, String amount) throws Exception {
        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/payments")
                        .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":" + amount + ",\"method\":\"CASH\",\"receivedAt\":\"2027-03-01T10:00:00Z\"}"))
                .andExpect(status().isOk());
    }

    private String paymentStatus(Stay stay) throws Exception {
        MvcResult reservation = mvc.perform(get("/api/reservations/" + stay.reservationId())
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk()).andReturn();
        return readField(reservation, "paymentStatus");
    }
}
