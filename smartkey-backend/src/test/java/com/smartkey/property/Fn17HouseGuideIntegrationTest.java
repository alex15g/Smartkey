package com.smartkey.property;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.fasterxml.jackson.databind.JsonNode;

//a21: the house guide is edited by the owner and shown only on the confirmed guest reservation page
class Fn17HouseGuideIntegrationTest extends Fn17Support {

    private static final String WIFI_BODY = "network lakehouse, password written by the owner";

    @Test
    void ownerManagesSectionsAndTheAuditNeverCopiesTheText() throws Exception {
        String owner = registerAndGetToken();
        publishProperty(owner);
        String cabinId = createCabin(owner);
        String propertyWide = create(owner, null, "Wi-Fi", WIFI_BODY, 1);
        String forCabin = create(owner, cabinId, "Aragaz", "turn the knob and press", 2);

        mvc.perform(get("/api/house-guide").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(propertyWide)).andExpect(jsonPath("$[0].cabinId").doesNotExist())
                .andExpect(jsonPath("$[1].id").value(forCabin)).andExpect(jsonPath("$[1].cabinName").value("cabana lac"));
        mvc.perform(put("/api/house-guide/" + propertyWide).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Internet\",\"body\":\"new text\",\"sortOrder\":3}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Internet"))
                .andExpect(jsonPath("$.sortOrder").value(3));
        mvc.perform(delete("/api/house-guide/" + forCabin).header("Authorization", bearer(owner)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/house-guide").header("Authorization", bearer(owner)))
                .andExpect(jsonPath("$.length()").value(1));

        assertThat(auditCount("HOUSE_GUIDE_SECTION_CREATED")).isGreaterThanOrEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log where action like 'HOUSE_GUIDE%' "
                + "and (detail like ? or detail like ?)", Integer.class, "%lakehouse%", "%new text%")).isZero();
        assertThat(jdbc.queryForObject("select detail from owner_audit_log where action = "
                + "'HOUSE_GUIDE_SECTION_UPDATED' and entity_id = ?", String.class, UUID.fromString(propertyWide)))
                .contains("title").contains("body").doesNotContain("new text");
    }

    @Test
    void anotherOwnerCannotReadChangeOrDeleteSectionsOrUseForeignCabins() throws Exception {
        String owner = registerAndGetToken();
        publishProperty(owner);
        String ownerCabin = createCabin(owner);
        String id = create(owner, null, "Wi-Fi", WIFI_BODY, 0);
        String intruder = registerAndGetToken();
        publishProperty(intruder);

        mvc.perform(get("/api/house-guide").header("Authorization", bearer(intruder)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(put("/api/house-guide/" + id).header("Authorization", bearer(intruder))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\",\"body\":\"y\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/house-guide/" + id).header("Authorization", bearer(intruder)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/house-guide").header("Authorization", bearer(intruder))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + ownerCabin + "\",\"title\":\"x\",\"body\":\"y\"}"))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select body from house_guide_sections where id = ?", String.class,
                UUID.fromString(id))).isEqualTo(WIFI_BODY);
    }

    @Test
    void invalidSectionsAreRejected() throws Exception {
        String owner = registerAndGetToken();
        publishProperty(owner);
        mvc.perform(post("/api/house-guide").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\" \",\"body\":\"y\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/house-guide").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"x\",\"body\":\"" + "a".repeat(4001) + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/house-guide").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"x\",\"body\":\"y\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void guestSeesThePropertyAndOwnCabinSectionsOnlyForAConfirmedStay() throws Exception {
        Booking booking = booking("PENDING");
        String otherCabin = createCabin(booking.ownerToken());
        create(booking.ownerToken(), null, "Wi-Fi", WIFI_BODY, 1);
        create(booking.ownerToken(), booking.cabinId(), "Soba", "stove text", 2);
        create(booking.ownerToken(), otherCabin, "Alta cabana", "other cabin text", 3);

        //a request waiting for the owner never gets the guide
        String hidden = mvc.perform(get("/api/public/reservations/" + booking.linkToken()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.houseGuide").isEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(hidden).doesNotContain("lakehouse");

        for (String state : new String[] {"CONFIRMED", "CHECKED_IN", "OVERDUE"}) {
            jdbc.update("update reservations set status = ? where id = ?", state, booking.reservationId());
            var result = mvc.perform(get("/api/public/reservations/" + booking.linkToken()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.houseGuide.length()").value(2))
                    .andExpect(jsonPath("$.houseGuide[0].title").value("Wi-Fi"))
                    .andExpect(jsonPath("$.houseGuide[1].title").value("Soba")).andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain("other cabin text");
            JsonNode root = json(result);
            assertThat(root.has("arrivalCode")).isFalse();
            assertThat(root.has("departureCode")).isFalse();
        }

        jdbc.update("update reservations set status = 'CHECKED_OUT' where id = ?", booking.reservationId());
        mvc.perform(get("/api/public/reservations/" + booking.linkToken()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.houseGuide").isEmpty());
    }

    @Test
    void thePublicPagesNeverContainTheGuide() throws Exception {
        Booking booking = booking("CONFIRMED");
        create(booking.ownerToken(), null, "Wi-Fi", WIFI_BODY, 1);

        String property = mvc.perform(get("/api/public/properties/" + booking.slug())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String cabin = mvc.perform(get("/api/public/properties/" + booking.slug() + "/cabins/" + booking.cabinId()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String cabins = mvc.perform(get("/api/public/properties/" + booking.slug() + "/cabins"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(property + cabin + cabins).doesNotContain("lakehouse").doesNotContain("houseGuide");
    }

    private String create(String token, String cabinId, String title, String body, int order) throws Exception {
        String cabin = cabinId == null ? "" : "\"cabinId\":\"" + cabinId + "\",";
        var result = mvc.perform(post("/api/house-guide").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{" + cabin + "\"title\":\"" + title + "\",\"body\":\"" + body
                                + "\",\"sortOrder\":" + order + "}"))
                .andExpect(status().isCreated()).andReturn();
        return json(result).get("id").asText();
    }
}
