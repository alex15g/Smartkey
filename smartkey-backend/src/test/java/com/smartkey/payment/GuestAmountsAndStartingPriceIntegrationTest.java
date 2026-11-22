package com.smartkey.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;

//L1: amounts on the guest page, L2: starting price on the public cabin
class GuestAmountsAndStartingPriceIntegrationTest extends PaymentFlowSupport {

    private static final ZoneId ZONE = ZoneId.of("Europe/Bucharest");

    @DynamicPropertySource
    static void messagingProperties(DynamicPropertyRegistry registry) {
        //the guest link is stored encrypted, so the context needs a message key
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        String encoded = Base64.getEncoder().encodeToString(key);
        registry.add("smartkey.messaging.encryption-key", () -> encoded);
        registry.add("smartkey.messaging.encryption-key-id", () -> "test-runtime-key");
    }

    private record Booking(String ownerToken, String reservationId, String guestToken, String slug, String cabinId) {
    }

    @Test
    void guestPageShowsTotalPaidAndAmountDueAndFollowsPaymentsAndRefunds() throws Exception {
        Booking booking = publicBooking(PRICING);
        MvcResult before = mvc.perform(get("/api/public/reservations/" + booking.guestToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priceCurrency").value("RON"))
                .andReturn();
        BigDecimal total = new BigDecimal(readField(before, "totalPrice"));
        assertThat(total).isGreaterThan(new BigDecimal("200"));
        assertThat(new BigDecimal(readField(before, "amountPaid"))).isEqualByComparingTo("0");
        assertThat(new BigDecimal(readField(before, "amountDue"))).isEqualByComparingTo(total);

        payAmount(booking, "100");
        MvcResult afterPayment = mvc.perform(get("/api/public/reservations/" + booking.guestToken()))
                .andExpect(status().isOk()).andReturn();
        assertThat(new BigDecimal(readField(afterPayment, "amountPaid"))).isEqualByComparingTo("100");
        assertThat(new BigDecimal(readField(afterPayment, "amountDue"))).isEqualByComparingTo(total.subtract(new BigDecimal("100")));

        refund(booking.ownerToken(), booking.reservationId(), "40").andExpect(status().isOk());
        MvcResult afterRefund = mvc.perform(get("/api/public/reservations/" + booking.guestToken()))
                .andExpect(status().isOk()).andReturn();
        assertThat(new BigDecimal(readField(afterRefund, "amountPaid"))).isEqualByComparingTo("60");
        assertThat(new BigDecimal(readField(afterRefund, "amountDue"))).isEqualByComparingTo(total.subtract(new BigDecimal("60")));

        payAmount(booking, total.subtract(new BigDecimal("60")).toPlainString());
        mvc.perform(get("/api/public/reservations/" + booking.guestToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amountDue").value(0))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"));
    }

    @Test
    void cabinListsAndDetailCarryTheLowestNightlyPrice() throws Exception {
        String token = createVerifiedOwnerToken();
        String slug = publishProperty(token);
        String cabinId = createCabin(token);
        String cabins = "/api/public/properties/" + slug + "/cabins";

        //no pricing yet: no starting price
        mvc.perform(get(cabins)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].startingPricePerNight").doesNotExist())
                .andExpect(jsonPath("$[0].startingPriceCurrency").doesNotExist());

        setPricing(token, cabinId, 200, "250");
        mvc.perform(get(cabins)).andExpect(jsonPath("$[0].startingPricePerNight").value(200.0))
                .andExpect(jsonPath("$[0].startingPriceCurrency").value("RON"));

        //a weekend price of zero means not set, it is not the lowest price
        setPricing(token, cabinId, 200, "0");
        mvc.perform(get(cabins)).andExpect(jsonPath("$[0].startingPricePerNight").value(200.0));

        //a cheaper weekend night counts
        setPricing(token, cabinId, 200, "120");
        mvc.perform(get(cabins + "/" + cabinId)).andExpect(jsonPath("$.startingPricePerNight").value(120.0));

        //a cheaper season that is not over counts, a season in the past does not
        setPricing(token, cabinId, 200, "250");
        LocalDate today = LocalDate.now(ZONE);
        season(token, cabinId, "future", today.plusDays(30), today.plusDays(60), 150);
        season(token, cabinId, "old", today.minusDays(400), today.minusDays(380), 50);
        mvc.perform(get(cabins)).andExpect(jsonPath("$[0].startingPricePerNight").value(150.0));

        //search results carry it too
        mvc.perform(get("/api/public/properties/" + slug + "/search?checkIn=" + today.plusDays(10)
                        + "&checkOut=" + today.plusDays(12) + "&guests=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].startingPricePerNight").value(150.0));
    }

    private Booking publicBooking(String pricing) throws Exception {
        String token = createVerifiedOwnerToken();
        String slug = publishProperty(token);
        String cabinId = createCabin(token);
        setPricingBody(token, cabinId, pricing);
        MvcResult created = mvc.perform(post("/api/public/properties/" + slug + "/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(slug, cabinId, "guest-amounts@example.test",
                                CHECK_IN, CHECK_OUT)))
                .andExpect(status().isCreated()).andReturn();
        String url = readField(created, "guestReservationUrl");
        return new Booking(token, readField(created, "id"), url.substring(url.lastIndexOf('/') + 1), slug, cabinId);
    }

    private void payAmount(Booking booking, String amount) throws Exception {
        mvc.perform(post("/api/reservations/" + booking.reservationId() + "/payments")
                        .header("Authorization", "Bearer " + booking.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":" + amount + ",\"method\":\"CASH\",\"receivedAt\":\"2027-03-01T10:00:00Z\"}"))
                .andExpect(status().isOk());
    }

    private void setPricing(String token, String cabinId, int base, String weekend) throws Exception {
        setPricingBody(token, cabinId, "{\"currency\":\"RON\",\"baseNightPrice\":" + base
                + ",\"weekendNightPrice\":" + weekend + ",\"cleaningFee\":0,\"extraGuestFee\":0,"
                + "\"includedGuests\":2,\"minNights\":1,\"longStayDiscountPercent\":0}");
    }

    private void setPricingBody(String token, String cabinId, String body) throws Exception {
        mvc.perform(put("/api/cabins/" + cabinId + "/pricing").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private void season(String token, String cabinId, String name, LocalDate from, LocalDate to, int night)
            throws Exception {
        mvc.perform(post("/api/cabins/" + cabinId + "/seasons").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"startDate\":\"" + from + "\",\"endDate\":\"" + to
                                + "\",\"nightPrice\":" + night + "}"))
                .andExpect(status().isCreated());
    }
}
