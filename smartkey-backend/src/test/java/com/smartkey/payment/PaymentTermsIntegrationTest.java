package com.smartkey.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;

class PaymentTermsIntegrationTest extends DeviceTestSupport {

    private static final String PRICING = """
            {"currency":"RON","baseNightPrice":200,"weekendNightPrice":250,"cleaningFee":100,
             "extraGuestFee":30,"includedGuests":2,"minNights":1,"longStayNights":5,
             "longStayDiscountPercent":10}
            """;
    private static final Instant CHECK_IN = Instant.parse("2027-03-09T13:00:00Z");
    private static final Instant CHECK_OUT = Instant.parse("2027-03-11T09:00:00Z");
    private static final String PAST = "2026-01-10T10:00:00Z";
    private static final String FUTURE = "2099-01-10T10:00:00Z";

    @Autowired
    private PaymentsDueService paymentsDue;

    private record Stay(String token, String reservationId, BigDecimal total) {
    }

    @Test
    void depositThenBalanceMoveTheStatusThroughDepositPaidToPaid() throws Exception {
        Stay stay = pricedStay();
        BigDecimal deposit = new BigDecimal("100.00");
        terms(stay, deposit.toPlainString(), "\"" + FUTURE + "\"", "\"" + FUTURE + "\"")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.depositAmount").value(deposit.doubleValue()))
                .andExpect(jsonPath("$.paymentStatus").value("NOT_RECORDED"))
                .andExpect(jsonPath("$.paymentOverdue").value(false));

        pay(stay, deposit.subtract(new BigDecimal("0.01")).toPlainString());
        assertThat(paymentStatus(stay)).isEqualTo("PARTIAL");
        pay(stay, "0.01");
        assertThat(paymentStatus(stay)).isEqualTo("DEPOSIT_PAID");
        pay(stay, stay.total().subtract(deposit).toPlainString());
        assertThat(paymentStatus(stay)).isEqualTo("PAID");
    }

    @Test
    void changingTheDepositRecomputesTheStatusOfAnExistingPayment() throws Exception {
        Stay stay = pricedStay();
        pay(stay, "50.00");
        assertThat(paymentStatus(stay)).isEqualTo("PARTIAL");

        terms(stay, "50.00", "null", "null").andExpect(status().isOk());
        assertThat(paymentStatus(stay)).isEqualTo("DEPOSIT_PAID");
        terms(stay, "80.00", "null", "null").andExpect(status().isOk());
        assertThat(paymentStatus(stay)).isEqualTo("PARTIAL");
        terms(stay, "0", "null", "null").andExpect(status().isOk())
                .andExpect(jsonPath("$.depositAmount").isEmpty());
        assertThat(paymentStatus(stay)).isEqualTo("PARTIAL");
    }

    @Test
    void invalidTermsAreRejectedAndNothingChanges() throws Exception {
        Stay stay = pricedStay();
        terms(stay, "-1", "null", "null").andExpect(status().isBadRequest());
        terms(stay, "10.123", "null", "null").andExpect(status().isBadRequest());
        terms(stay, stay.total().add(BigDecimal.ONE).toPlainString(), "null", "null")
                .andExpect(status().isUnprocessableEntity());
        terms(stay, "10", "\"" + FUTURE + "\"", "\"" + PAST + "\"").andExpect(status().isUnprocessableEntity());

        assertThat(jdbc.queryForObject("select count(*) from reservations where id = ? and deposit_amount is not null",
                Integer.class, UUID.fromString(stay.reservationId()))).isZero();
        //the deposit equal to the total is allowed
        terms(stay, stay.total().toPlainString(), "null", "null").andExpect(status().isOk());
    }

    @Test
    void depositNeedsAPriceAndRejectedRequestsHaveNoTerms() throws Exception {
        String token = createVerifiedOwnerToken();
        String unpriced = createReservation(token, createCabin(token), CHECK_IN, CHECK_OUT);
        terms(token, unpriced, "10", "null", "null").andExpect(status().isUnprocessableEntity());
        //due dates alone are allowed without a price
        terms(token, unpriced, "null", "\"" + FUTURE + "\"", "null").andExpect(status().isOk());

        String slug = publishProperty(token);
        String cabinId = pricedCabin(token);
        MvcResult booked = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(slug, cabinId, "guest@example.test", CHECK_IN, CHECK_OUT)))
                .andExpect(status().isCreated()).andReturn();
        String requestId = readField(booked, "id");
        mvc.perform(post("/api/reservations/" + requestId + "/reject").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"dates not available\"}"))
                .andExpect(status().isOk());
        terms(token, requestId, "10", "null", "null").andExpect(status().isUnprocessableEntity());
    }

    @Test
    void termsStayInsideTheOwnersReservationsAndNeedAuthentication() throws Exception {
        Stay stay = pricedStay();
        String intruder = createVerifiedOwnerToken();

        terms(intruder, stay.reservationId(), "10", "null", "null").andExpect(status().isNotFound());
        terms(intruder, UUID.randomUUID().toString(), "10", "null", "null").andExpect(status().isNotFound());
        mvc.perform(put("/api/reservations/" + stay.reservationId() + "/payments/terms")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"depositAmount\":10}"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select deposit_amount from reservations where id = ?", BigDecimal.class,
                UUID.fromString(stay.reservationId()))).isNull();
    }

    @Test
    void overdueFlagsFollowTheDueDatesAndTheStatus() throws Exception {
        Stay stay = pricedStay();
        BigDecimal deposit = new BigDecimal("100.00");
        terms(stay, deposit.toPlainString(), "\"" + PAST + "\"", "\"" + PAST + "\"")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.depositOverdue").value(true))
                .andExpect(jsonPath("$.balanceOverdue").value(true))
                .andExpect(jsonPath("$.paymentOverdue").value(true));

        pay(stay, "100.00");
        mvc.perform(get("/api/reservations/" + stay.reservationId()).header("Authorization", "Bearer " + stay.token()))
                .andExpect(jsonPath("$.paymentStatus").value("DEPOSIT_PAID"))
                .andExpect(jsonPath("$.depositOverdue").value(false))
                .andExpect(jsonPath("$.balanceOverdue").value(true));

        pay(stay, stay.total().subtract(deposit).toPlainString());
        mvc.perform(get("/api/reservations/" + stay.reservationId()).header("Authorization", "Bearer " + stay.token()))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.paymentOverdue").value(false));
    }

    @Test
    void cancelledReservationIsNeverOverdue() throws Exception {
        Stay stay = pricedStay();
        terms(stay, "100.00", "\"" + PAST + "\"", "\"" + PAST + "\"").andExpect(status().isOk());
        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/cancel")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentOverdue").value(false));
    }

    @Test
    void paymentsDueUsesTheGivenClockAndOnlyTheOwnersReservations() throws Exception {
        Stay stay = pricedStay();
        Instant now = Instant.parse("2026-12-01T12:00:00Z");
        Instant depositDue = now.minus(Duration.ofDays(2));
        Instant balanceDue = now.plus(Duration.ofDays(3));
        terms(stay, "100.00", "\"" + depositDue + "\"", "\"" + balanceDue + "\"").andExpect(status().isOk());
        UUID ownerId = ownerOf(stay);
        UUID reservationId = UUID.fromString(stay.reservationId());

        PaymentsDueService.PaymentsDue result = paymentsDue.forOwner(ownerId, now);
        assertThat(result.overdueCount()).isEqualTo(1);
        assertThat(result.upcomingCount()).isEqualTo(1);
        assertThat(result.items()).extracting(PaymentsDueService.PaymentDue::kind)
                .containsExactly("DEPOSIT", "BALANCE");
        assertThat(result.items().get(0).overdue()).isTrue();
        assertThat(result.items().get(0).reservationId()).isEqualTo(reservationId);

        //the same data one week earlier: the deposit is not due yet and the balance is outside the window
        PaymentsDueService.PaymentsDue earlier = paymentsDue.forOwner(ownerId, now.minus(Duration.ofDays(7)));
        assertThat(earlier.overdueCount()).isZero();
        assertThat(earlier.items()).extracting(PaymentsDueService.PaymentDue::kind).containsExactly("DEPOSIT");

        //after the deposit is paid it drops out of the list
        pay(stay, "100.00");
        assertThat(paymentsDue.forOwner(ownerId, now).items()).extracting(PaymentsDueService.PaymentDue::kind)
                .containsExactly("BALANCE");
        assertThat(paymentsDue.forOwner(UUID.randomUUID(), now).items()).isEmpty();
    }

    @Test
    void dashboardExposesOverdueCountsAndTheListToTheOwnerOnly() throws Exception {
        Stay stay = pricedStay();
        terms(stay, "100.00", "\"" + PAST + "\"", "null").andExpect(status().isOk());
        String other = createVerifiedOwnerToken();
        Instant from = Instant.now().minusSeconds(86400);
        Instant to = Instant.now().plusSeconds(86400);

        mvc.perform(get("/api/owner/dashboard").header("Authorization", "Bearer " + stay.token())
                        .param("from", from.toString()).param("to", to.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.payments_overdue").value(1))
                .andExpect(jsonPath("$.counts.payments_due").value(0))
                .andExpect(jsonPath("$.paymentsDue[0].reservationId").value(stay.reservationId()))
                .andExpect(jsonPath("$.paymentsDue[0].kind").value("DEPOSIT"))
                .andExpect(jsonPath("$.paymentsDue[0].overdue").value(true));
        mvc.perform(get("/api/owner/dashboard").header("Authorization", "Bearer " + other)
                        .param("from", from.toString()).param("to", to.toString()))
                .andExpect(jsonPath("$.counts.payments_overdue").value(0))
                .andExpect(jsonPath("$.paymentsDue").isEmpty());
    }

    private UUID ownerOf(Stay stay) {
        return jdbc.queryForObject("select p.owner_id from reservations r join cabins c on c.id = r.cabin_id "
                + "join properties p on p.id = c.property_id where r.id = ?", UUID.class,
                UUID.fromString(stay.reservationId()));
    }

    private Stay pricedStay() throws Exception {
        String token = createVerifiedOwnerToken();
        String cabinId = pricedCabin(token);
        String reservationId = createReservation(token, cabinId, CHECK_IN, CHECK_OUT);
        MvcResult reservation = mvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        BigDecimal total = new BigDecimal(readField(reservation, "totalPrice"));
        assertThat(total).isGreaterThan(new BigDecimal("200"));
        return new Stay(token, reservationId, total);
    }

    private String pricedCabin(String token) throws Exception {
        String cabinId = createCabin(token);
        mvc.perform(put("/api/cabins/" + cabinId + "/pricing").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(PRICING))
                .andExpect(status().isOk());
        return cabinId;
    }

    private ResultActions terms(Stay stay, String deposit, String depositDue, String balanceDue) throws Exception {
        return terms(stay.token(), stay.reservationId(), deposit, depositDue, balanceDue);
    }

    private ResultActions terms(String token, String reservationId, String deposit, String depositDue,
                                String balanceDue) throws Exception {
        return mvc.perform(put("/api/reservations/" + reservationId + "/payments/terms")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"depositAmount\":" + deposit + ",\"depositDueAt\":" + depositDue
                        + ",\"balanceDueAt\":" + balanceDue + "}"));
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
