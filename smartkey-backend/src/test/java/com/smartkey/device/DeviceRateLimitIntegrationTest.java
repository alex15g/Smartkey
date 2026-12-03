package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.smartkey.access.service.CodeHasher;
import com.smartkey.device.domain.EventType;

@TestPropertySource(properties = {
        "smartkey.rate-limit.access-per-device=1",
        "smartkey.rate-limit.access-per-cabin=100"
})
class DeviceRateLimitIntegrationTest extends DeviceTestSupport {

    @Autowired
    private CodeHasher hasher;

    @Test
    void overLimitMqttScanIsDeniedWithoutHandlerFailureOrSensitivePersistence() throws Exception {
        Setup setup = setupAroundNow();
        String firstCode = generatedNumericValue();
        String secondCode = generatedNumericValue();
        scan(setup, firstCode);

        org.assertj.core.api.Assertions.assertThatCode(() -> scan(setup, secondCode)).doesNotThrowAnyException();

        assertThat(eventTypesOf(setup)).contains(EventType.ACCESS_LOCKED_OUT);
        assertThat(jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and detail like ?",
                Integer.class, java.util.UUID.fromString(setup.keyBoxId()), "%" + firstCode + "%")).isZero();
        assertThat(jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and detail like ?",
                Integer.class, java.util.UUID.fromString(setup.keyBoxId()), "%" + secondCode + "%")).isZero();
        assertThat(commandsOf(setup)).hasSize(2);
    }

    //r10b: the limit refuses every scan of the window, but only the first refusal alerts the owner
    @Test
    void rateLimitAlertsTheOwnerOncePerWindowAndAgainInTheNextWindow() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, generatedNumericValue());
        for (int i = 0; i < 4; i++) {
            scan(setup, generatedNumericValue());
        }

        assertThat(countOf(setup, EventType.ACCESS_LOCKED_OUT)).isEqualTo(1);
        assertThat(lockoutNotificationsOf(setup)).isEqualTo(1);
        //the later refusals stay in the history, as refused scans and as deny commands
        assertThat(countOf(setup, EventType.SCAN_REJECTED)).isEqualTo(4);
        assertThat(commandsOf(setup).stream().filter(command -> command.getPayload().contains("LOCKED_OUT")).count())
                .isEqualTo(4);

        //a new window starts a new episode
        jdbc.update("update rate_limit_windows set window_started_at = now() - interval '2 hours', "
                + "expires_at = now() - interval '1 second' "
                + "where scope = 'access-device' and subject_hash = ?",
                hasher.hashPrivateIdentifier("rate-limit:access-device", setup.deviceId()));
        scan(setup, generatedNumericValue());
        scan(setup, generatedNumericValue());
        scan(setup, generatedNumericValue());

        assertThat(countOf(setup, EventType.ACCESS_LOCKED_OUT)).isEqualTo(2);
        assertThat(lockoutNotificationsOf(setup)).isEqualTo(2);
    }

    private long countOf(Setup setup, EventType type) {
        return eventTypesOf(setup).stream().filter(found -> found == type).count();
    }

    private int lockoutNotificationsOf(Setup setup) {
        return jdbc.queryForObject("select count(*) from owner_notifications where category = "
                + "'DEVICE_ACCESS_LOCKED_OUT' and entity_id = ?", Integer.class, UUID.fromString(setup.keyBoxId()));
    }

    private String generatedNumericValue() {
        return String.format("%06d", Math.floorMod(java.util.UUID.randomUUID().hashCode(), 1_000_000));
    }
}
