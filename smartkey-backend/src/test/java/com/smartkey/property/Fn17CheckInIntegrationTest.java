package com.smartkey.property;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

//a12: the guest completes a minimal online check-in on the reservation page
class Fn17CheckInIntegrationTest extends Fn17Support {

    @Test
    void guestSubmitsAndEditsTheCheckInAndTheOwnerSeesIt() throws Exception {
        Booking booking = booking("CONFIRMED");
        mvc.perform(get("/api/public/reservations/" + booking.linkToken())).andExpect(status().isOk())
                .andExpect(jsonPath("$.checkInAllowed").value(true))
                .andExpect(jsonPath("$.houseRules").value("Fara fumat"))
                .andExpect(jsonPath("$.onlineCheckIn").doesNotExist());
        mvc.perform(get("/api/reservations/" + booking.reservationId() + "/check-in")
                .header("Authorization", bearer(booking.ownerToken()))).andExpect(status().isNoContent());

        submit(booking.linkToken(), "{\"estimatedArrivalTime\":\"18:30\",\"vehiclePlate\":\"b 123 abc\","
                + "\"rulesAccepted\":true}").andExpect(status().isOk())
                .andExpect(jsonPath("$.estimatedArrivalTime").value("18:30:00"))
                .andExpect(jsonPath("$.vehiclePlate").value("B 123 ABC"));
        submit(booking.linkToken(), "{\"estimatedArrivalTime\":\"20:00\",\"rulesAccepted\":true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.vehiclePlate").doesNotExist());

        assertThat(count(booking.reservationId())).isEqualTo(1);
        mvc.perform(get("/api/public/reservations/" + booking.linkToken())).andExpect(status().isOk())
                .andExpect(jsonPath("$.onlineCheckIn.estimatedArrivalTime").value("20:00:00"));
        mvc.perform(get("/api/reservations/" + booking.reservationId() + "/check-in")
                        .header("Authorization", bearer(booking.ownerToken())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estimatedArrivalTime").value("20:00:00"));
    }

    @Test
    void anotherOwnerCannotReadTheCheckIn() throws Exception {
        Booking booking = booking("CONFIRMED");
        submit(booking.linkToken(), "{\"estimatedArrivalTime\":\"18:30\",\"rulesAccepted\":true}")
                .andExpect(status().isOk());
        String intruder = registerAndGetToken();

        mvc.perform(get("/api/reservations/" + booking.reservationId() + "/check-in")
                .header("Authorization", bearer(intruder))).andExpect(status().isNotFound());
        mvc.perform(get("/api/reservations/" + booking.reservationId() + "/check-in"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidInputAndStatesAreRejected() throws Exception {
        Booking booking = booking("CONFIRMED");
        submit(booking.linkToken(), "{\"estimatedArrivalTime\":\"18:30\",\"rulesAccepted\":false}")
                .andExpect(status().isBadRequest());
        submit(booking.linkToken(), "{\"estimatedArrivalTime\":\"18:30\"}").andExpect(status().isBadRequest());
        submit(booking.linkToken(), "{\"rulesAccepted\":true}").andExpect(status().isBadRequest());
        submit(booking.linkToken(), "{\"estimatedArrivalTime\":\"18:30\",\"vehiclePlate\":\"<script>x</script>\","
                + "\"rulesAccepted\":true}").andExpect(status().isBadRequest());
        submit(booking.linkToken(), "{\"estimatedArrivalTime\":\"18:30\",\"vehiclePlate\":\"" + "A".repeat(17)
                + "\",\"rulesAccepted\":true}").andExpect(status().isBadRequest());
        submit("not-a-real-token", "{\"estimatedArrivalTime\":\"18:30\",\"rulesAccepted\":true}")
                .andExpect(status().isNotFound());
        assertThat(count(booking.reservationId())).isZero();

        String valid = "{\"estimatedArrivalTime\":\"18:30\",\"rulesAccepted\":true}";
        for (String state : new String[] {"PENDING", "CHECKED_IN", "OVERDUE", "CHECKED_OUT"}) {
            jdbc.update("update reservations set status = ? where id = ?", state, booking.reservationId());
            submit(booking.linkToken(), valid).andExpect(status().isUnprocessableEntity());
            if ("PENDING".equals(state)) {
                mvc.perform(get("/api/public/reservations/" + booking.linkToken()))
                        .andExpect(jsonPath("$.checkInAllowed").value(false));
            }
        }
        assertThat(count(booking.reservationId())).isZero();
    }

    @Test
    void anonymizationDeletesTheCheckInAndRevokesTheLink() throws Exception {
        Booking booking = booking("CONFIRMED");
        submit(booking.linkToken(), "{\"estimatedArrivalTime\":\"18:30\",\"vehiclePlate\":\"B 123 ABC\","
                + "\"rulesAccepted\":true}").andExpect(status().isOk());
        assertThat(count(booking.reservationId())).isEqualTo(1);
        jdbc.update("update reservations set status = 'CHECKED_OUT' where id = ?", booking.reservationId());

        mvc.perform(post("/api/reservations/" + booking.reservationId() + "/anonymize")
                .header("Authorization", bearer(booking.ownerToken()))).andExpect(status().isOk());

        assertThat(count(booking.reservationId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from reservation_checkins where vehicle_plate = ?",
                Integer.class, "B 123 ABC")).isZero();
        submit(booking.linkToken(), "{\"estimatedArrivalTime\":\"18:30\",\"rulesAccepted\":true}")
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/reservations/" + booking.reservationId() + "/check-in")
                .header("Authorization", bearer(booking.ownerToken()))).andExpect(status().isNoContent());
    }

    private ResultActions submit(String token, String body) throws Exception {
        return mvc.perform(post("/api/public/reservations/" + token + "/check-in")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int count(UUID reservationId) {
        return jdbc.queryForObject("select count(*) from reservation_checkins where reservation_id = ?",
                Integer.class, reservationId);
    }
}
