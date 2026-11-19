package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;

//s-3: the public booking needs the privacy consent and stores when and for which notice it was given
class PublicBookingPrivacyConsentTest extends DeviceTestSupport {

    private static final String ACCEPTED = "\"privacyAccepted\":true";

    @Test
    void bookingWithoutAcceptedPrivacyNoticeIsRejectedAndNothingIsStored() throws Exception {
        Fixture fixture = fixture();
        String refused = body(fixture, 100).replace(ACCEPTED, "\"privacyAccepted\":false");
        String missing = body(fixture, 100).replace("," + ACCEPTED, "");
        assertThat(missing).doesNotContain("privacyAccepted");

        post(refused).andExpect(status().isBadRequest());
        post(missing).andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("select count(*) from reservations where cabin_id = ?::uuid", Integer.class,
                fixture.cabinId())).isZero();
    }

    @Test
    void acceptedBookingStoresTheConsentTimeAndNoticeVersion() throws Exception {
        Fixture fixture = fixture();
        Instant before = Instant.now().minusSeconds(5);

        MvcResult created = post(body(fixture, 120)).andExpect(status().isCreated()).andReturn();

        UUID id = UUID.fromString(readField(created, "id"));
        Map<String, Object> row = jdbc.queryForMap("select privacy_accepted_at, privacy_notice_version, "
                + "terms_accepted_at, anonymized_at from reservations where id = ?", id);
        assertThat(row.get("privacy_notice_version")).isEqualTo("placeholder-1");
        assertThat(((java.sql.Timestamp) row.get("privacy_accepted_at")).toInstant()).isAfter(before);
        assertThat(row.get("privacy_accepted_at")).isEqualTo(row.get("terms_accepted_at"));
        assertThat(row.get("anonymized_at")).isNull();
    }

    @Test
    void ownerBookingRecordsNoPrivacyConsent() throws Exception {
        Fixture fixture = fixture();
        UUID id = UUID.fromString(createReservation(fixture.token(), fixture.cabinId(),
                Instant.now().plus(130, ChronoUnit.DAYS), Instant.now().plus(132, ChronoUnit.DAYS)));

        Map<String, Object> row = jdbc.queryForMap(
                "select privacy_accepted_at, privacy_notice_version from reservations where id = ?", id);
        assertThat(row.get("privacy_accepted_at")).isNull();
        assertThat(row.get("privacy_notice_version")).isNull();
    }

    private record Fixture(String token, String slug, String cabinId) {
    }

    private Fixture fixture() throws Exception {
        String token = registerAndGetToken();
        return new Fixture(token, publishProperty(token), createCabin(token));
    }

    private String body(Fixture fixture, int daysAhead) throws Exception {
        Instant checkIn = Instant.now().plus(daysAhead, ChronoUnit.DAYS);
        return publicReservationBody(fixture.slug(), fixture.cabinId(), "consent-" + UUID.randomUUID() + "@example.test",
                checkIn, checkIn.plus(2, ChronoUnit.DAYS));
    }

    private ResultActions post(String body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/reservations")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
