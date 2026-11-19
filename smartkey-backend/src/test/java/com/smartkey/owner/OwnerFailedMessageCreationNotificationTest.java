package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.smartkey.device.DeviceTestSupport;

//the test profile has no message encryption key, so messages are stored as failed when they are created
class OwnerFailedMessageCreationNotificationTest extends DeviceTestSupport {

    @Test
    void messageStoredAsFailedAtCreationNotifiesTheOwnerOncePerMessage() throws Exception {
        Setup setup = setupStay(Instant.now().plus(5, ChronoUnit.DAYS), Instant.now().plus(7, ChronoUnit.DAYS));
        UUID reservationId = UUID.fromString(setup.reservationId());

        int failedMessages = jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and status = 'FAILED'", Integer.class, reservationId);
        int notifications = jdbc.queryForObject("select count(*) from owner_notifications where category = "
                + "'GUEST_MESSAGE_FAILED' and entity_id = ?", Integer.class, reservationId);

        assertThat(failedMessages).isPositive();
        assertThat(notifications).isEqualTo(failedMessages);
        assertThat(jdbc.queryForObject("select count(distinct source_id) from owner_notifications where category = "
                + "'GUEST_MESSAGE_FAILED' and entity_id = ?", Integer.class, reservationId)).isEqualTo(failedMessages);
    }
}
