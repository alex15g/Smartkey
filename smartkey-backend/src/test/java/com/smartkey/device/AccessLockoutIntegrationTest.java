package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.smartkey.access.config.AccessProperties;
import com.smartkey.device.domain.EventType;

//wrong pins come through the same scan path as the box uses, the lock time is moved by changing the stored attempts
//the rate limits are raised so only the lockout is under test
@TestPropertySource(properties = {
        "smartkey.rate-limit.access-per-device=1000",
        "smartkey.rate-limit.access-per-cabin=1000"
})
class AccessLockoutIntegrationTest extends DeviceTestSupport {

    private static final String WRONG_PIN = "000000";

    @Autowired
    private AccessProperties accessProperties;

    @Test
    void lockoutDefaultsMatchTheFirmware() {
        assertThat(accessProperties.maxFailedAttempts()).isEqualTo(5);
        assertThat(accessProperties.lockoutWindow()).isEqualTo(java.time.Duration.ofMinutes(5));
    }

    @Test
    void fifthRefusalStartsTheLockAndAlertsTheOwnerOnce() throws Exception {
        Setup setup = setupAroundNow();
        String pin = issueCode(setup);

        for (int i = 0; i < 4; i++) {
            scan(setup, WRONG_PIN);
        }
        assertThat(lockoutAlertsOf(setup)).isZero();

        scan(setup, WRONG_PIN);
        assertThat(lockoutAlertsOf(setup)).isEqualTo(1);
        assertThat(notificationsOf(setup)).isEqualTo(1);

        //the right pin is refused during the lock, without a new alert or notification
        scan(setup, pin);
        scan(setup, WRONG_PIN);
        scan(setup, WRONG_PIN);
        assertThat(latestCommand(setup).getPayload()).contains("LOCKED_OUT");
        assertThat(lockoutAlertsOf(setup)).isEqualTo(1);
        assertThat(notificationsOf(setup)).isEqualTo(1);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.SCAN_ACCEPTED);
        assertThat(eventTypesOf(setup).stream().filter(type -> type == EventType.SCAN_REJECTED).count()).isEqualTo(8);
    }

    @Test
    void fourRefusalsDoNotLock() throws Exception {
        Setup setup = setupAroundNow();
        String pin = issueCode(setup);

        for (int i = 0; i < 4; i++) {
            scan(setup, WRONG_PIN);
        }
        scan(setup, pin);

        assertThat(eventTypesOf(setup)).contains(EventType.SCAN_ACCEPTED);
        assertThat(lockoutAlertsOf(setup)).isZero();
    }

    @Test
    void lockEndsFiveMinutesAfterTheFifthRefusal() throws Exception {
        Setup setup = setupAroundNow();
        String pin = issueCode(setup);
        for (int i = 0; i < 5; i++) {
            scan(setup, WRONG_PIN);
        }

        //4 minutes later the cabin is still locked
        moveAttemptsBack(setup, 4);
        scan(setup, pin);
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.SCAN_ACCEPTED);
        assertThat(lockoutAlertsOf(setup)).isEqualTo(1);

        //5 minutes after the fifth refusal the right pin works again
        moveAttemptsBack(setup, 1);
        scan(setup, pin);
        assertThat(eventTypesOf(setup)).contains(EventType.SCAN_ACCEPTED);
    }

    @Test
    void newEpisodeAfterTheLockAlertsAgain() throws Exception {
        Setup setup = setupAroundNow();
        for (int i = 0; i < 5; i++) {
            scan(setup, WRONG_PIN);
        }
        moveAttemptsBack(setup, 6);

        //the old refusals are not counted again, five new ones are needed
        for (int i = 0; i < 4; i++) {
            scan(setup, WRONG_PIN);
        }
        assertThat(lockoutAlertsOf(setup)).isEqualTo(1);
        scan(setup, WRONG_PIN);

        assertThat(lockoutAlertsOf(setup)).isEqualTo(2);
        assertThat(notificationsOf(setup)).isEqualTo(2);
    }

    @Test
    void refusalsSpreadOverMoreThanTheWindowDoNotLock() throws Exception {
        Setup setup = setupAroundNow();
        String pin = issueCode(setup);
        for (int i = 0; i < 3; i++) {
            scan(setup, WRONG_PIN);
        }
        moveAttemptsBack(setup, 6);
        for (int i = 0; i < 2; i++) {
            scan(setup, WRONG_PIN);
        }

        scan(setup, pin);

        assertThat(eventTypesOf(setup)).contains(EventType.SCAN_ACCEPTED);
        assertThat(lockoutAlertsOf(setup)).isZero();
    }

    @Test
    void cabinsAreLockedIndependently() throws Exception {
        Setup locked = setupAroundNow();
        Setup free = setupAroundNow();
        String freePin = issueCode(free);
        for (int i = 0; i < 5; i++) {
            scan(locked, WRONG_PIN);
        }

        scan(free, freePin);

        assertThat(lockoutAlertsOf(locked)).isEqualTo(1);
        assertThat(eventTypesOf(free)).contains(EventType.SCAN_ACCEPTED);
        assertThat(lockoutAlertsOf(free)).isZero();
    }

    private void moveAttemptsBack(Setup setup, int minutes) {
        jdbc.update("update access_attempts set attempted_at = attempted_at - make_interval(mins => ?) "
                + "where cabin_id = ?", minutes, UUID.fromString(setup.cabinId()));
    }

    private long lockoutAlertsOf(Setup setup) {
        return eventTypesOf(setup).stream().filter(type -> type == EventType.ACCESS_LOCKED_OUT).count();
    }

    private int notificationsOf(Setup setup) {
        return jdbc.queryForObject("select count(*) from owner_notifications where category = "
                + "'DEVICE_ACCESS_LOCKED_OUT' and entity_id = ?", Integer.class, UUID.fromString(setup.keyBoxId()));
    }
}
