package com.smartkey.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;

//shared steps for the payment, refund, penalty and pro-forma tests
abstract class PaymentFlowSupport extends DeviceTestSupport {

    static final String PRICING = """
            {"currency":"RON","baseNightPrice":200,"weekendNightPrice":250,"cleaningFee":100,
             "extraGuestFee":30,"includedGuests":2,"minNights":1,"longStayNights":5,
             "longStayDiscountPercent":10}
            """;
    static final Instant CHECK_IN = Instant.parse("2027-03-09T13:00:00Z");
    static final Instant CHECK_OUT = Instant.parse("2027-03-11T09:00:00Z");

    record Stay(String token, String reservationId, BigDecimal total) {
    }

    Stay pricedStay() throws Exception {
        String token = createVerifiedOwnerToken();
        String cabinId = createCabin(token);
        mvc.perform(put("/api/cabins/" + cabinId + "/pricing").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(PRICING))
                .andExpect(status().isOk());
        String reservationId = createReservation(token, cabinId, CHECK_IN, CHECK_OUT);
        MvcResult reservation = mvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        BigDecimal total = new BigDecimal(readField(reservation, "totalPrice"));
        assertThat(total).isGreaterThan(new BigDecimal("200"));
        return new Stay(token, reservationId, total);
    }

    void pay(Stay stay, String amount) throws Exception {
        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/payments")
                        .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":" + amount + ",\"method\":\"CASH\",\"receivedAt\":\"2027-03-01T10:00:00Z\"}"))
                .andExpect(status().isOk());
    }

    ResultActions refund(String token, String reservationId, String amount) throws Exception {
        return mvc.perform(post("/api/reservations/" + reservationId + "/refunds")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":" + amount + ",\"method\":\"BANK_TRANSFER\",\"refundedAt\":\"2027-03-05T10:00:00Z\","
                        + "\"note\":\"cancelled by the guest\"}"));
    }

    ResultActions refund(Stay stay, String amount) throws Exception {
        return refund(stay.token(), stay.reservationId(), amount);
    }

    ResultActions penalty(String token, String reservationId, String amount, String note) throws Exception {
        return mvc.perform(put("/api/reservations/" + reservationId + "/cancellation-penalty")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":" + amount + ",\"note\":" + (note == null ? "null" : "\"" + note + "\"") + "}"));
    }

    ResultActions terms(Stay stay, String deposit, String depositDue, String balanceDue) throws Exception {
        return mvc.perform(put("/api/reservations/" + stay.reservationId() + "/payments/terms")
                .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"depositAmount\":" + deposit + ",\"depositDueAt\":" + depositDue
                        + ",\"balanceDueAt\":" + balanceDue + "}"));
    }

    void cancel(Stay stay) throws Exception {
        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/cancel")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk());
    }

    String paymentStatus(Stay stay) throws Exception {
        MvcResult reservation = mvc.perform(get("/api/reservations/" + stay.reservationId())
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk()).andReturn();
        return readField(reservation, "paymentStatus");
    }

    UUID ownerOf(Stay stay) {
        return jdbc.queryForObject("select p.owner_id from reservations r join cabins c on c.id = r.cabin_id "
                + "join properties p on p.id = c.property_id where r.id = ?", UUID.class,
                UUID.fromString(stay.reservationId()));
    }
}
