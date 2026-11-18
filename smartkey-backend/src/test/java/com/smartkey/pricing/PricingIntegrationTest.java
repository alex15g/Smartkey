package com.smartkey.pricing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartkey.support.PostgresTestBase;

@AutoConfigureMockMvc
class PricingIntegrationTest extends PostgresTestBase {

    private static final String PRICING = """
            {"currency":"RON","baseNightPrice":200,"weekendNightPrice":250,"cleaningFee":100,
             "extraGuestFee":30,"includedGuests":2,"minNights":1,"longStayNights":5,
             "longStayDiscountPercent":10}
            """;

    private static final String WINTER = """
            {"name":"winter","startDate":"2026-12-20","endDate":"2027-01-03",
             "nightPrice":300,"weekendNightPrice":400,"minNights":3}
            """;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void ownerConfiguresPricingAndGuestsSeeTheQuote() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        savePricing(token, cabinId).andExpect(status().isOk())
                .andExpect(jsonPath("$.baseNightPrice").value(200.0));

        mvc.perform(get(quoteUrl(cabinId, "2026-12-07T14:00:00Z", "2026-12-09T11:00:00Z", 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nights").value(2))
                .andExpect(jsonPath("$.total").value(500.0));
    }

    @Test
    void seasonChangesTheQuoteAndEnforcesMinimumNights() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        savePricing(token, cabinId).andExpect(status().isOk());
        mvc.perform(post("/api/cabins/" + cabinId + "/seasons").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(WINTER))
                .andExpect(status().isCreated());

        mvc.perform(get(quoteUrl(cabinId, "2026-12-25T14:00:00Z", "2026-12-28T11:00:00Z", 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1200.0));
        mvc.perform(get(quoteUrl(cabinId, "2026-12-25T14:00:00Z", "2026-12-27T11:00:00Z", 2)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void overlappingSeasonReturnsConflict() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        mvc.perform(post("/api/cabins/" + cabinId + "/seasons").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(WINTER))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/cabins/" + cabinId + "/seasons").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"overlap","startDate":"2026-12-30","endDate":"2027-01-10","nightPrice":350}
                                """))
                .andExpect(status().isConflict());
    }

    @Test
    void deletedSeasonNoLongerApplies() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        savePricing(token, cabinId).andExpect(status().isOk());
        MvcResult created = mvc.perform(post("/api/cabins/" + cabinId + "/seasons")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(WINTER))
                .andExpect(status().isCreated()).andReturn();
        String seasonId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(delete("/api/cabins/" + cabinId + "/seasons/" + seasonId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        mvc.perform(get(quoteUrl(cabinId, "2026-12-25T14:00:00Z", "2026-12-27T11:00:00Z", 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(600.0));
    }

    @Test
    void otherOwnerCannotReadOrChangePricing() throws Exception {
        String cabinId = createCabin(registerAndGetToken());
        String intruder = registerAndGetToken();

        savePricing(intruder, cabinId).andExpect(status().isNotFound());
        mvc.perform(get("/api/cabins/" + cabinId + "/pricing").header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
    }

    @Test
    void pricingEndpointsRequireLogin() throws Exception {
        mvc.perform(put("/api/cabins/" + UUID.randomUUID() + "/pricing")
                        .contentType(MediaType.APPLICATION_JSON).content(PRICING))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void quoteWithoutPricingReturnsNotFound() throws Exception {
        String cabinId = createCabin(registerAndGetToken());

        mvc.perform(get(quoteUrl(cabinId, "2026-12-07T14:00:00Z", "2026-12-09T11:00:00Z", 2)))
                .andExpect(status().isNotFound());
    }

    @Test
    void manualReservationStoresThePriceSnapshot() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        savePricing(token, cabinId).andExpect(status().isOk());

        mvc.perform(post("/api/reservations/manual").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cabinId":"%s","guestName":"ion popescu","guestEmail":"ion@example.com",
                                 "guestCount":2,"checkIn":"2026-12-07T14:00:00Z","checkOut":"2026-12-09T11:00:00Z"}
                                """.formatted(cabinId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalPrice").value(500.0))
                .andExpect(jsonPath("$.currency").value("RON"));
    }

    @Test
    void reservationBelowMinimumNightsIsRejected() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        savePricing(token, cabinId).andExpect(status().isOk());
        mvc.perform(post("/api/cabins/" + cabinId + "/seasons").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(WINTER))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/reservations/manual").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cabinId":"%s","guestName":"ion popescu","guestEmail":"ion@example.com",
                                 "guestCount":2,"checkIn":"2026-12-25T14:00:00Z","checkOut":"2026-12-26T11:00:00Z"}
                                """.formatted(cabinId)))
                .andExpect(status().isUnprocessableEntity());
    }

    private org.springframework.test.web.servlet.ResultActions savePricing(String token, String cabinId)
            throws Exception {
        return mvc.perform(put("/api/cabins/" + cabinId + "/pricing").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(PRICING));
    }

    private String quoteUrl(String cabinId, String checkIn, String checkOut, int guests) {
        return "/api/public/cabins/" + cabinId + "/quote?checkIn=" + checkIn + "&checkOut=" + checkOut
                + "&guests=" + guests;
    }

    private String registerAndGetToken() throws Exception {
        return createVerifiedOwnerToken();
    }

    private String createCabin(String token) throws Exception {
        MvcResult current = mvc.perform(get("/api/properties/me/public-profile")
                        .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn();
        String slug = objectMapper.readTree(current.getResponse().getContentAsString()).get("slug").asText();
        String profile = """
                {"slug":"%s","name":"Test property","description":"Public test stay","location":"Brasov",
                 "publicEmail":"host@example.test","publicPhone":"","publicVisible":true,
                 "checkInTime":"15:00:00","checkOutTime":"11:00:00","timezone":"Europe/Bucharest",
                 "currency":"EUR","termsVersion":"terms-1","termsText":"Terms",
                 "cancellationPolicyVersion":"cancel-1","cancellationPolicy":"Cancellation policy",
                 "guestCancellationEnabled":true,"cancellationDeadlineHours":24,"paymentMethods":[
                   {"method":"CASH","enabled":true,"instructions":"Pay at property"},
                   {"method":"BANK_TRANSFER","enabled":false,"instructions":""},
                   {"method":"REVOLUT","enabled":false,"instructions":""}]}
                """.formatted(slug);
        mvc.perform(put("/api/properties/me/public-profile").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(profile)).andExpect(status().isOk());
        MvcResult result = mvc.perform(post("/api/cabins").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"cabana lac\",\"description\":\"langa lac\",\"capacity\":4,"
                                + "\"houseRules\":\"\",\"facilities\":[\"Wi-Fi\"],\"featured\":true}"))
                .andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }
}
