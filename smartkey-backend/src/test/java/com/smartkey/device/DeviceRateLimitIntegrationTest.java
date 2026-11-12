package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import com.smartkey.device.domain.EventType;

@TestPropertySource(properties = {
        "smartkey.rate-limit.access-per-device=1",
        "smartkey.rate-limit.access-per-cabin=100"
})
class DeviceRateLimitIntegrationTest extends DeviceTestSupport {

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

    private String generatedNumericValue() {
        return String.format("%06d", Math.floorMod(java.util.UUID.randomUUID().hashCode(), 1_000_000));
    }
}
