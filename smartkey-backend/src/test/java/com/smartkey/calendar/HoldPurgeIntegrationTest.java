package com.smartkey.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.smartkey.device.DeviceTestSupport;

//the job is called by hand, timers are off in tests
class HoldPurgeIntegrationTest extends DeviceTestSupport {

    @Autowired
    private ReservationHoldService holds;

    @Test
    void expiredHoldsAreRemovedAndActiveOnesStay() throws Exception {
        Setup setup = setupAroundNow();
        Instant first = Instant.now().plusSeconds(2 * 86400);
        UUID justExpired = createHold(setup, first);
        UUID longExpired = createHold(setup, first.plusSeconds(2 * 86400));
        UUID active = createHold(setup, first.plusSeconds(4 * 86400));
        expire(justExpired, "1 second");
        expire(longExpired, "10 days");

        int removed = holds.purgeExpired();

        assertThat(removed).isGreaterThanOrEqualTo(2);
        assertThat(exists(justExpired)).isFalse();
        assertThat(exists(longExpired)).isFalse();
        assertThat(exists(active)).isTrue();
    }

    @Test
    void purgingAgainChangesNothing() throws Exception {
        Setup setup = setupAroundNow();
        UUID active = createHold(setup, Instant.now().plusSeconds(2 * 86400));

        holds.purgeExpired();
        holds.purgeExpired();

        assertThat(exists(active)).isTrue();
    }

    @Test
    void periodOfAPurgedHoldCanBeHeldAgain() throws Exception {
        Setup setup = setupAroundNow();
        Instant start = Instant.now().plusSeconds(2 * 86400);
        UUID expired = createHold(setup, start);
        expire(expired, "1 second");
        holds.purgeExpired();

        assertThat(createHold(setup, start)).isNotNull();
    }

    private UUID createHold(Setup setup, Instant start) throws Exception {
        String body = "{\"cabinId\":\"" + setup.cabinId() + "\",\"startAt\":\"" + start + "\",\"endAt\":\""
                + start.plusSeconds(86400) + "\",\"reason\":\"purge test\"}";
        var created = mvc.perform(post("/api/calendar/holds").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText());
    }

    private void expire(UUID holdId, String ago) {
        jdbc.update("update calendar_reservation_holds set created_at=now()-interval '11 days', "
                + "expires_at=now()-interval '" + ago + "' where id=?", holdId);
    }

    private boolean exists(UUID holdId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from calendar_reservation_holds where id=?)", Boolean.class, holdId));
    }
}
