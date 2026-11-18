package com.smartkey.calendar;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.smartkey.device.DeviceTestSupport;

class ReservationHoldIntegrationTest extends DeviceTestSupport {

    @Test
    void holdBlocksBookingsUntilItExpiresAndRemainsOwnerScoped() throws Exception {
        Setup setup = setupAroundNow();
        Instant checkIn = Instant.now().plusSeconds(172800);
        Instant checkOut = checkIn.plusSeconds(86400);
        String body = holdBody(setup.cabinId(), checkIn, checkOut);
        var created = mvc.perform(post("/api/calendar/holds").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.expiresAt").exists()).andReturn();
        UUID holdId = UUID.fromString(objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText());

        mvc.perform(post("/api/reservations/manual").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reservationBody(setup.cabinId(), checkIn, checkOut)))
                .andExpect(status().isConflict());

        String otherOwner = createVerifiedOwnerToken();
        mvc.perform(get("/api/calendar/holds").header("Authorization", "Bearer " + otherOwner)
                        .param("from", Instant.now().toString()).param("to", checkOut.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(delete("/api/calendar/holds/" + holdId).header("Authorization", "Bearer " + otherOwner))
                .andExpect(status().isNotFound());

        jdbc.update("update calendar_reservation_holds set created_at=now()-interval '1 day', "
                + "expires_at=now()-interval '1 second' where id=?", holdId);
        mvc.perform(post("/api/reservations/manual").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reservationBody(setup.cabinId(), checkIn, checkOut)))
                .andExpect(status().isCreated());
    }

    @Test
    void ownerCanReleaseHoldBeforeItsExpiry() throws Exception {
        Setup setup = setupAroundNow();
        Instant checkIn = Instant.now().plusSeconds(172800);
        Instant checkOut = checkIn.plusSeconds(86400);
        var created = mvc.perform(post("/api/calendar/holds").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON).content(holdBody(setup.cabinId(), checkIn, checkOut)))
                .andExpect(status().isCreated()).andReturn();
        UUID holdId = UUID.fromString(objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText());

        mvc.perform(delete("/api/calendar/holds/" + holdId).header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/calendar/holds").header("Authorization", "Bearer " + setup.token())
                        .param("from", Instant.now().toString()).param("to", checkOut.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void holdRejectsInvalidExpiryAndConflictingPeriods() throws Exception {
        Setup setup = setupAroundNow();
        Instant start = Instant.now().plusSeconds(172800);
        Instant end = start.plusSeconds(86400);
        String expired = "{\"cabinId\":\"" + setup.cabinId() + "\",\"startAt\":\"" + start
                + "\",\"endAt\":\"" + end + "\",\"expiresAt\":\"" + Instant.now().minusSeconds(1)
                + "\",\"reason\":\"expired\"}";
        mvc.perform(post("/api/calendar/holds").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON).content(expired))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/calendar/holds").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON).content(holdBody(setup.cabinId(), start, end)))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/calendar/holds").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON).content(holdBody(setup.cabinId(), start, end)))
                .andExpect(status().isConflict());
    }

    private String holdBody(String cabinId, Instant from, Instant to) {
        return "{\"cabinId\":\"" + cabinId + "\",\"startAt\":\"" + from + "\",\"endAt\":\"" + to
                + "\",\"reason\":\"Airbnb request\"}";
    }

    private String reservationBody(String cabinId, Instant from, Instant to) {
        return "{\"cabinId\":\"" + cabinId + "\",\"guestName\":\"Test guest\","
                + "\"guestEmail\":\"guest@example.test\",\"guestCount\":1,\"checkIn\":\"" + from
                + "\",\"checkOut\":\"" + to + "\"}";
    }
}
