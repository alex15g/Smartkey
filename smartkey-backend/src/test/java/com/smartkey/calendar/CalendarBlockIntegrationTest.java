package com.smartkey.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartkey.device.DeviceTestSupport;

class CalendarBlockIntegrationTest extends DeviceTestSupport {

    private static final Instant START = Instant.parse("2027-05-10T12:00:00Z");
    private static final Instant END = Instant.parse("2027-05-12T09:00:00Z");

    @Test
    void blockIsStoredListedAndRemovedFromPublicAvailability() throws Exception {
        Owner owner = owner();
        assertThat(unavailable(owner)).isEmpty();

        MvcResult created = block(owner.token(), owner.cabinId(), START, END, "  roof repair  ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("roof repair")).andReturn();
        UUID blockId = UUID.fromString(readField(created, "id"));

        assertThat(jdbc.queryForObject("select reason from calendar_blocks where id = ? and start_at = ? and end_at = ?",
                String.class, blockId, java.sql.Timestamp.from(START), java.sql.Timestamp.from(END)))
                .isEqualTo("roof repair");
        list(owner.token(), "?from=2027-05-01T00:00:00Z&to=2027-06-01T00:00:00Z&cabinId=" + owner.cabinId())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(blockId.toString()));
        list(owner.token(), "?from=2027-06-01T00:00:00Z&to=2027-07-01T00:00:00Z")
                .andExpect(jsonPath("$.length()").value(0));
        assertThat(unavailable(owner)).hasSize(1);

        mvc.perform(delete("/api/calendar/blocks/" + blockId + "/cabins/" + owner.cabinId())
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select count(*) from calendar_blocks where id = ?", Integer.class, blockId)).isZero();
        assertThat(unavailable(owner)).isEmpty();
        mvc.perform(delete("/api/calendar/blocks/" + blockId + "/cabins/" + owner.cabinId())
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidIntervalsAndRequestsAreRejected() throws Exception {
        Owner owner = owner();

        block(owner.token(), owner.cabinId(), START, START, "empty").andExpect(status().isUnprocessableEntity());
        block(owner.token(), owner.cabinId(), END, START, "reversed").andExpect(status().isUnprocessableEntity());
        block(owner.token(), owner.cabinId(), START, END, " ").andExpect(status().isBadRequest());
        block(owner.token(), owner.cabinId(), START, END, "x".repeat(301)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/calendar/blocks/cabins/" + owner.cabinId()).header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"startAt\":\"" + START + "\",\"reason\":\"x\"}"))
                .andExpect(status().isBadRequest());
        list(owner.token(), "?from=2027-06-01T00:00:00Z&to=2027-05-01T00:00:00Z")
                .andExpect(status().isUnprocessableEntity());

        assertThat(blockCount(owner)).isZero();
    }

    @Test
    void blockRespectsReservationsAndTheHalfOpenInterval() throws Exception {
        Owner owner = owner();
        createReservation(owner.token(), owner.cabinId(), START, END);

        block(owner.token(), owner.cabinId(), START.minusSeconds(3600), START.plusSeconds(3600), "overlap")
                .andExpect(status().isConflict());
        block(owner.token(), owner.cabinId(), END.minusSeconds(60), END.plusSeconds(86_400), "overlap end")
                .andExpect(status().isConflict());
        //check-out is excluded, a block may start exactly when the stay ends and end when it starts
        block(owner.token(), owner.cabinId(), END, END.plusSeconds(86_400), "after").andExpect(status().isOk());
        block(owner.token(), owner.cabinId(), START.minusSeconds(86_400), START, "before").andExpect(status().isOk());

        assertThat(blockCount(owner)).isEqualTo(2);
    }

    @Test
    void reservationsAndOtherBlocksCannotUseABlockedPeriod() throws Exception {
        Owner owner = owner();
        block(owner.token(), owner.cabinId(), START, END, "owner stay").andExpect(status().isOk());

        block(owner.token(), owner.cabinId(), START.plusSeconds(3600), END.plusSeconds(3600), "second")
                .andExpect(status().isConflict());
        mvc.perform(post("/api/reservations/manual").header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reservationBody(owner.cabinId(), START.plusSeconds(3600), END.plusSeconds(86_400))))
                .andExpect(status().isConflict());
        String adjacent = createReservation(owner.token(), owner.cabinId(), END, END.plusSeconds(86_400));

        assertThat(adjacent).isNotBlank();
        assertThat(blockCount(owner)).isEqualTo(1);
    }

    @Test
    void activeHoldPreventsABlock() throws Exception {
        Owner owner = owner();
        mvc.perform(post("/api/calendar/holds").header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + owner.cabinId() + "\",\"startAt\":\"" + START + "\",\"endAt\":\""
                                + END + "\",\"reason\":\"phone booking\"}"))
                .andExpect(status().is2xxSuccessful());

        block(owner.token(), owner.cabinId(), START, END, "repairs").andExpect(status().isConflict());
        assertThat(blockCount(owner)).isZero();
    }

    @Test
    void expiredHoldNoLongerPreventsABlock() throws Exception {
        Owner owner = owner();
        mvc.perform(post("/api/calendar/holds").header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + owner.cabinId() + "\",\"startAt\":\"" + START + "\",\"endAt\":\""
                                + END + "\",\"reason\":\"phone booking\"}"))
                .andExpect(status().is2xxSuccessful());
        //same way the hold tests age a hold: its expiry moves into the past
        jdbc.update("update calendar_reservation_holds set created_at = now() - interval '1 day', "
                + "expires_at = now() - interval '1 second' where cabin_id = ?",
                UUID.fromString(owner.cabinId()));

        block(owner.token(), owner.cabinId(), START, END, "repairs").andExpect(status().isOk());
        assertThat(blockCount(owner)).isEqualTo(1);
    }

    @Test
    void blocksAreOwnerScopedAndRequireAuthentication() throws Exception {
        Owner owner = owner();
        MvcResult created = block(owner.token(), owner.cabinId(), START, END, "private").andExpect(status().isOk()).andReturn();
        String blockId = readField(created, "id");
        String intruder = createVerifiedOwnerToken();
        String intruderCabin = createCabin(intruder);

        block(intruder, owner.cabinId(), END, END.plusSeconds(86_400), "foreign").andExpect(status().isNotFound());
        list(intruder, "?from=2027-05-01T00:00:00Z&to=2027-06-01T00:00:00Z")
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        list(intruder, "?from=2027-05-01T00:00:00Z&to=2027-06-01T00:00:00Z&cabinId=" + owner.cabinId())
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/calendar/blocks/" + blockId + "/cabins/" + owner.cabinId())
                        .header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        //the right block id with a cabin of another owner does not delete it either
        mvc.perform(delete("/api/calendar/blocks/" + blockId + "/cabins/" + intruderCabin)
                        .header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/calendar/blocks?from=2027-05-01T00:00:00Z&to=2027-06-01T00:00:00Z"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/calendar/blocks/cabins/" + owner.cabinId()).contentType(MediaType.APPLICATION_JSON)
                        .content(blockBody(START, END, "anonymous")))
                .andExpect(status().isUnauthorized());

        assertThat(blockCount(owner)).isEqualTo(1);
    }

    private record Owner(String token, String slug, String cabinId) {
    }

    private Owner owner() throws Exception {
        String token = createVerifiedOwnerToken();
        String slug = publishProperty(token);
        return new Owner(token, slug, createCabin(token));
    }

    private ResultActions block(String token, String cabinId, Instant start, Instant end, String reason) throws Exception {
        return mvc.perform(post("/api/calendar/blocks/cabins/" + cabinId).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(blockBody(start, end, reason)));
    }

    private String blockBody(Instant start, Instant end, String reason) throws Exception {
        return objectMapper.writeValueAsString(java.util.Map.of("startAt", start.toString(), "endAt", end.toString(),
                "reason", reason));
    }

    private ResultActions list(String token, String query) throws Exception {
        return mvc.perform(get("/api/calendar/blocks" + query).header("Authorization", "Bearer " + token));
    }

    private String reservationBody(String cabinId, Instant checkIn, Instant checkOut) {
        return """
                {"cabinId":"%s","guestName":"ion popescu","guestEmail":"ion@example.com","guestCount":2,
                 "checkIn":"%s","checkOut":"%s"}
                """.formatted(cabinId, checkIn, checkOut);
    }

    private JsonNode unavailable(Owner owner) throws Exception {
        String body = mvc.perform(get("/api/public/properties/" + owner.slug() + "/cabins/" + owner.cabinId()
                        + "/availability?from=2027-05-01&to=2027-05-31"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("unavailablePeriods");
    }

    private int blockCount(Owner owner) {
        return jdbc.queryForObject("select count(*) from calendar_blocks where cabin_id = ?", Integer.class,
                UUID.fromString(owner.cabinId()));
    }
}
