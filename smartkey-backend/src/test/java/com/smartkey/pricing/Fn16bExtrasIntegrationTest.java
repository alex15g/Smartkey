package com.smartkey.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

//fn-16b (a14, b22): extras chosen in the quote and the booking, copied to the reservation
class Fn16bExtrasIntegrationTest extends Fn16bSupport {

    @Test
    void guestsSeeOnlyTheActiveExtrasOfTheCabinAndTheProperty() throws Exception {
        Fixture first = fixture();
        Fixture second = secondCabin(first);
        createExtra(first.token(), "sauna", "PER_STAY", "50", null, true);
        createExtra(first.token(), "firewood", "PER_NIGHT", "20", first.cabinId(), true);
        createExtra(first.token(), "hot-tub", "PER_STAY", "80", second.cabinId(), true);
        createExtra(first.token(), "switched-off", "PER_STAY", "10", null, false);

        mvc.perform(get("/api/public/cabins/" + first.cabinId() + "/extras")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].name").value("firewood"))
                .andExpect(jsonPath("$[1].name").value("sauna")).andExpect(jsonPath("$[1].currency").value("RON"));
        mvc.perform(get("/api/public/cabins/" + second.cabinId() + "/extras")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].name").value("hot-tub"));
    }

    @Test
    void quoteAddsThePerStayAndPerNightExtrasWithoutAnyDiscount() throws Exception {
        Fixture fixture = fixture();
        String sauna = createExtra(fixture.token(), "sauna", "PER_STAY", "50", null, true);
        String firewood = createExtra(fixture.token(), "firewood", "PER_NIGHT", "20", null, true);

        quote(fixture, 30, 32, List.of(sauna, firewood), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.extras.length()").value(2))
                .andExpect(jsonPath("$.extras[0].name").value("firewood"))
                .andExpect(jsonPath("$.extras[0].units").value(2))
                .andExpect(jsonPath("$.extras[0].lineTotal").value(40.0))
                .andExpect(jsonPath("$.extras[1].units").value(1))
                .andExpect(jsonPath("$.extrasTotal").value(90.0))
                //400 for two nights + 100 cleaning + 90 extras
                .andExpect(jsonPath("$.total").value(590.0));
        quote(fixture, 30, 32, null, null).andExpect(jsonPath("$.extras.length()").value(0))
                .andExpect(jsonPath("$.total").value(500.0));
    }

    @Test
    void quoteRefusesAnUnknownSwitchedOffOrForeignExtra() throws Exception {
        Fixture fixture = fixture();
        String off = createExtra(fixture.token(), "off", "PER_STAY", "10", null, false);
        Fixture other = fixture();
        String foreign = createExtra(other.token(), "foreign", "PER_STAY", "10", null, true);
        String forOtherCabin = createExtra(fixture.token(), "other-cabin", "PER_STAY", "10",
                secondCabin(fixture).cabinId(), true);

        for (String id : List.of(UUID.randomUUID().toString(), off, foreign, forOtherCabin)) {
            quote(fixture, 30, 32, List.of(id), null).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.detail").value("a selected extra is not available"));
        }
    }

    @Test
    void bookingStoresTheExtrasAsASnapshotThatLaterEditsDoNotChange() throws Exception {
        Fixture fixture = fixture();
        String sauna = createExtra(fixture.token(), "sauna", "PER_STAY", "50", null, true);
        String firewood = createExtra(fixture.token(), "firewood", "PER_NIGHT", "20", null, true);

        MvcResult created = book(fixture, "extras@example.test", 40, 42, List.of(sauna, firewood), null, null)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.totalPrice").value(590.0)).andReturn();
        UUID reservationId = UUID.fromString(readField(created, "id"));

        assertThat(count("select count(*) from reservation_extras where reservation_id = ?", reservationId))
                .isEqualTo(2);
        //the owner raises the price and switches the extra off afterwards
        send(put("/api/extras/" + sauna), fixture.token(),
                "{\"name\":\"sauna\",\"price\":999,\"mode\":\"PER_STAY\",\"active\":false}").andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select unit_price from reservation_extras where reservation_id = ? "
                + "and name = 'sauna'", java.math.BigDecimal.class, reservationId)).isEqualByComparingTo("50");
        assertThat(jdbc.queryForObject("select total_price from reservations where id = ?",
                java.math.BigDecimal.class, reservationId)).isEqualByComparingTo("590");
        send(get("/api/reservations/" + reservationId + "/extras"), fixture.token(), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].name").value("sauna")).andExpect(jsonPath("$[1].unitPrice").value(50.0));
    }

    @Test
    void anotherOwnerCannotReadTheExtrasOfAReservation() throws Exception {
        Fixture fixture = fixture();
        String sauna = createExtra(fixture.token(), "sauna", "PER_STAY", "50", null, true);
        MvcResult created = book(fixture, "private@example.test", 40, 42, List.of(sauna), null, null)
                .andExpect(status().isCreated()).andReturn();
        String otherToken = registerAndGetToken();

        send(get("/api/reservations/" + readField(created, "id") + "/extras"), otherToken, null)
                .andExpect(status().isNotFound());
    }

    @Test
    void bookingWithAnExtraThatIsNotAvailableIsRefusedAndNothingIsStored() throws Exception {
        Fixture fixture = fixture();
        String off = createExtra(fixture.token(), "off", "PER_STAY", "10", null, false);

        book(fixture, "refused@example.test", 40, 42, List.of(off), null, null)
                .andExpect(status().isUnprocessableEntity());
        book(fixture, "refused@example.test", 40, 42, List.of(UUID.randomUUID().toString()), null, null)
                .andExpect(status().isUnprocessableEntity());

        assertThat(count("select count(*) from reservations where cabin_id = ?::uuid", fixture.cabinId())).isZero();
    }

    @Test
    void extrasNeedAPricedCabin() throws Exception {
        String token = registerAndGetToken();
        Fixture unpriced = new Fixture(token, publishProperty(token), createCabin(token));
        String sauna = createExtra(token, "sauna", "PER_STAY", "50", null, true);

        book(unpriced, "nopricing@example.test", 40, 42, List.of(sauna), null, null)
                .andExpect(status().isUnprocessableEntity());

        assertThat(count("select count(*) from reservations where cabin_id = ?::uuid", unpriced.cabinId())).isZero();
    }

    @Test
    void replayWithTheSameKeyAndTheExtrasInAnotherOrderCreatesNoSecondReservation() throws Exception {
        Fixture fixture = fixture();
        String sauna = createExtra(fixture.token(), "sauna", "PER_STAY", "50", null, true);
        String firewood = createExtra(fixture.token(), "firewood", "PER_NIGHT", "20", null, true);
        String key = "extras-" + UUID.randomUUID();

        MvcResult first = book(fixture, "replay@example.test", 40, 42, List.of(sauna, firewood), null, key)
                .andExpect(status().isCreated()).andReturn();
        MvcResult second = book(fixture, "replay@example.test", 40, 42, List.of(firewood, sauna), null, key)
                .andExpect(status().isCreated()).andReturn();

        assertThat(readField(second, "id")).isEqualTo(readField(first, "id"));
        assertThat(count("select count(*) from reservations where cabin_id = ?::uuid", fixture.cabinId()))
                .isEqualTo(1);
        assertThat(count("select count(*) from reservation_extras where reservation_id = ?::uuid",
                readField(first, "id"))).isEqualTo(2);
    }

    @Test
    void ownerEditOfDatesKeepsThePriceOfAReservationWithExtras() throws Exception {
        Fixture fixture = fixture();
        String sauna = createExtra(fixture.token(), "sauna", "PER_STAY", "50", null, true);
        MvcResult created = book(fixture, "edit@example.test", 40, 42, List.of(sauna), null, null)
                .andExpect(status().isCreated()).andReturn();
        String id = readField(created, "id");

        send(put("/api/reservations/" + id), fixture.token(), "{\"guestName\":\"test guest\","
                + "\"guestEmail\":\"edit@example.test\",\"guestCount\":2,\"checkIn\":\"" + at(40, 15)
                + "\",\"checkOut\":\"" + at(43, 11) + "\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPrice").value(550.0));
    }
}
