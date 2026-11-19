package com.smartkey.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartkey.device.DeviceTestSupport;

//fn-16a (b37, b38): last-minute and gap-night rules through the owner and the public endpoints
class Fn16aPricingRulesIntegrationTest extends DeviceTestSupport {

    private static final ZoneId ZONE = ZoneId.of("Europe/Bucharest");

    private record Fixture(String token, String cabinId) {
    }

    @Test
    void newRulesAreSavedReturnedAndAuditedWithOldAndNewValues() throws Exception {
        Fixture fixture = fixture();

        savePricing(fixture, rules("null", 0, "null", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lastMinuteDays").doesNotExist())
                .andExpect(jsonPath("$.gapMaxNights").doesNotExist());
        savePricing(fixture, rules("7", 15, "2", 20)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lastMinuteDays").value(7))
                .andExpect(jsonPath("$.lastMinuteDiscountPercent").value(15.0))
                .andExpect(jsonPath("$.gapMaxNights").value(2))
                .andExpect(jsonPath("$.gapDiscountPercent").value(20.0));

        mvc.perform(get("/api/cabins/" + fixture.cabinId() + "/pricing")
                        .header("Authorization", "Bearer " + fixture.token()))
                .andExpect(jsonPath("$.lastMinuteDays").value(7));
        assertThat(latestAudit(fixture)).isEqualTo("lastMinuteDays none -> 7; lastMinuteDiscountPercent 0.00 -> 15.00; "
                + "gapMaxNights none -> 2; gapDiscountPercent 0.00 -> 20.00");
    }

    @Test
    void pricingWithoutTheNewFieldsKeepsTheRulesOff() throws Exception {
        Fixture fixture = fixture();

        savePricing(fixture, "{\"currency\":\"RON\",\"baseNightPrice\":200,\"cleaningFee\":100,\"extraGuestFee\":30,"
                + "\"includedGuests\":2,\"minNights\":1,\"longStayDiscountPercent\":0}").andExpect(status().isOk())
                .andExpect(jsonPath("$.lastMinuteDiscountPercent").value(0.0))
                .andExpect(jsonPath("$.gapDiscountPercent").value(0.0));
    }

    @Test
    void invalidRuleValuesAreRejected() throws Exception {
        Fixture fixture = fixture();

        savePricing(fixture, rules("7", 101, "2", 20)).andExpect(status().isBadRequest());
        savePricing(fixture, rules("-1", 10, "2", 20)).andExpect(status().isBadRequest());
        savePricing(fixture, rules("7", 10, "0", 20)).andExpect(status().isBadRequest());
        savePricing(fixture, rules("7", 10, "31", 20)).andExpect(status().isBadRequest());
        savePricing(fixture, rules("7", 10, "2", -5)).andExpect(status().isBadRequest());
    }

    @Test
    void anotherOwnerCannotChangeTheRules() throws Exception {
        Fixture fixture = fixture();
        savePricing(fixture, rules("null", 0, "null", 0)).andExpect(status().isOk());
        String otherToken = registerAndGetToken();

        mvc.perform(put("/api/cabins/" + fixture.cabinId() + "/pricing").header("Authorization", "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON).content(rules("7", 15, "2", 20)))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/cabins/" + fixture.cabinId() + "/pricing")
                        .header("Authorization", "Bearer " + fixture.token()))
                .andExpect(jsonPath("$.lastMinuteDiscountPercent").value(0.0));
    }

    @Test
    void lastMinuteDiscountAppearsInThePublicQuoteOnlyInsideTheWindow() throws Exception {
        Fixture fixture = fixture();
        savePricing(fixture, rules("10", 20, "null", 0)).andExpect(status().isOk());

        JsonNode near = quote(fixture, daysFromToday(5, 15), daysFromToday(7, 11));
        JsonNode far = quote(fixture, daysFromToday(60, 15), daysFromToday(62, 11));

        BigDecimal accommodation = near.get("accommodation").decimalValue();
        assertThat(near.get("lastMinuteDiscount").decimalValue())
                .isEqualByComparingTo(accommodation.multiply(new BigDecimal("0.20")));
        assertThat(near.get("total").decimalValue()).isEqualByComparingTo(accommodation
                .subtract(near.get("lastMinuteDiscount").decimalValue()).add(new BigDecimal("100")));
        assertThat(far.get("lastMinuteDiscount").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void stayFillingAGapBetweenTwoReservationsIsAllowedBelowTheMinimumAndDiscounted() throws Exception {
        Fixture fixture = fixture();
        //reservations from day 100 to 102 and from day 105 to 107 leave three free nights
        //they are created before the pricing, because the minimum of 5 nights would refuse them
        createReservation(fixture.token(), fixture.cabinId(), daysFromToday(100, 15), daysFromToday(102, 11));
        createReservation(fixture.token(), fixture.cabinId(), daysFromToday(105, 15), daysFromToday(107, 11));
        savePricing(fixture, rules("null", 0, "3", 25).replace("\"minNights\":1", "\"minNights\":5"))
                .andExpect(status().isOk());

        JsonNode gap = quote(fixture, daysFromToday(102, 15), daysFromToday(105, 11));

        assertThat(gap.get("nights").asInt()).isEqualTo(3);
        assertThat(gap.get("gapDiscount").decimalValue()).isEqualByComparingTo(
                gap.get("accommodation").decimalValue().multiply(new BigDecimal("0.25")));
    }

    @Test
    void stayThatDoesNotFillTheWholeGapOrHasNoNeighbourKeepsTheMinimum() throws Exception {
        Fixture fixture = fixture();
        createReservation(fixture.token(), fixture.cabinId(), daysFromToday(100, 15), daysFromToday(102, 11));
        createReservation(fixture.token(), fixture.cabinId(), daysFromToday(105, 15), daysFromToday(107, 11));
        savePricing(fixture, rules("null", 0, "3", 25).replace("\"minNights\":1", "\"minNights\":5"))
                .andExpect(status().isOk());

        //touches only the left reservation
        quoteExpecting(fixture, daysFromToday(102, 15), daysFromToday(104, 11), 422);
        //touches only the right reservation
        quoteExpecting(fixture, daysFromToday(103, 15), daysFromToday(105, 11), 422);
        //free dates with no neighbours
        quoteExpecting(fixture, daysFromToday(200, 15), daysFromToday(202, 11), 422);
    }

    @Test
    void calendarBlockCountsAsANeighbourOfAGap() throws Exception {
        Fixture fixture = fixture();
        createReservation(fixture.token(), fixture.cabinId(), daysFromToday(120, 15), daysFromToday(122, 11));
        savePricing(fixture, rules("null", 0, "3", 25).replace("\"minNights\":1", "\"minNights\":5"))
                .andExpect(status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/calendar/blocks/cabins/" + fixture.cabinId())
                        .header("Authorization", "Bearer " + fixture.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"startAt\":\"" + daysFromToday(124, 15) + "\",\"endAt\":\""
                                + daysFromToday(126, 11) + "\",\"reason\":\"maintenance\"}"))
                .andExpect(status().isOk());

        JsonNode gap = quote(fixture, daysFromToday(122, 15), daysFromToday(124, 11));

        assertThat(gap.get("nights").asInt()).isEqualTo(2);
        assertThat(gap.get("gapDiscount").decimalValue().signum()).isPositive();
    }

    private Fixture fixture() throws Exception {
        String token = registerAndGetToken();
        publishProperty(token);
        return new Fixture(token, createCabin(token));
    }

    private ResultActions savePricing(Fixture fixture, String body) throws Exception {
        return mvc.perform(put("/api/cabins/" + fixture.cabinId() + "/pricing")
                .header("Authorization", "Bearer " + fixture.token())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String rules(String lastMinuteDays, int lastMinutePercent, String gapMaxNights, int gapPercent) {
        return "{\"currency\":\"RON\",\"baseNightPrice\":200,\"weekendNightPrice\":250,\"cleaningFee\":100,"
                + "\"extraGuestFee\":30,\"includedGuests\":2,\"minNights\":1,\"longStayDiscountPercent\":0,"
                + "\"lastMinuteDays\":" + lastMinuteDays + ",\"lastMinuteDiscountPercent\":" + lastMinutePercent
                + ",\"gapMaxNights\":" + gapMaxNights + ",\"gapDiscountPercent\":" + gapPercent + "}";
    }

    private JsonNode quote(Fixture fixture, Instant checkIn, Instant checkOut) throws Exception {
        String body = quoteRequest(fixture, checkIn, checkOut).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        return objectMapper.readTree(body);
    }

    private void quoteExpecting(Fixture fixture, Instant checkIn, Instant checkOut, int expected) throws Exception {
        assertThat(quoteRequest(fixture, checkIn, checkOut).andReturn().getResponse().getStatus()).isEqualTo(expected);
    }

    private ResultActions quoteRequest(Fixture fixture, Instant checkIn, Instant checkOut) throws Exception {
        return mvc.perform(get("/api/public/cabins/" + UUID.fromString(fixture.cabinId()) + "/quote")
                .param("checkIn", checkIn.toString()).param("checkOut", checkOut.toString()).param("guests", "2"));
    }

    //the property uses the bucharest zone, so the local day and hour are fixed even across a clock change
    private static Instant daysFromToday(int days, int hour) {
        return LocalDate.now(ZONE).plusDays(days).atTime(hour, 0).atZone(ZONE).toInstant();
    }

    private String latestAudit(Fixture fixture) {
        return jdbc.queryForObject("select detail from owner_audit_log where entity_id = ?::uuid "
                + "and action = 'PRICING_UPDATED' order by created_at desc, id desc limit 1", String.class,
                fixture.cabinId());
    }
}
