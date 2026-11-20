package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.smartkey.device.service.DeviceCleanupService;

//the job is called by hand, timers are off in tests
class DeadLetterRetentionIntegrationTest extends DeviceTestSupport {

    @Autowired
    private DeviceCleanupService cleanup;

    @BeforeEach
    void clearOwnRows() {
        jdbc.update("delete from device_dead_letters where dedup_key like 'retention-%'");
    }

    @Test
    void rowsOlderThanTheRetentionAreRemovedAndTheOthersStay() {
        insert("retention-old", 400);
        insert("retention-just-over", 91);
        insert("retention-just-inside", 89);
        insert("retention-fresh", 0);

        int removed = cleanup.purgeDeadLetters();

        assertThat(removed).isGreaterThanOrEqualTo(2);
        assertThat(remaining()).containsExactlyInAnyOrder("retention-just-inside", "retention-fresh");
    }

    @Test
    void aBacklogLargerThanOneBatchIsRemovedInSeveralBatches() {
        for (int index = 0; index < 5; index++) {
            insert("retention-backlog-" + index, 200 + index);
        }
        insert("retention-kept", 1);

        int removed = cleanup.purgeDeadLetters(2);

        assertThat(removed).isGreaterThanOrEqualTo(5);
        assertThat(remaining()).containsExactly("retention-kept");
    }

    @Test
    void aMessageThatKeepsFailingStaysBecauseTheLastFailureCounts() {
        jdbc.update("insert into device_dead_letters (dedup_key, topic, reason, first_failed_at, last_failed_at, attempts) "
                + "values ('retention-repeating', 'smartkey/x', 'INVALID_PAYLOAD', now() - interval '300 days', "
                + "now() - interval '2 days', 7)");

        cleanup.purgeDeadLetters();

        assertThat(remaining()).containsExactly("retention-repeating");
    }

    @Test
    void emptyTableIsNotAnError() {
        assertThat(cleanup.purgeDeadLetters()).isGreaterThanOrEqualTo(0);
    }

    private void insert(String key, int daysOld) {
        jdbc.update("insert into device_dead_letters (dedup_key, topic, reason, first_failed_at, last_failed_at) "
                + "values (?, 'smartkey/x', 'INVALID_PAYLOAD', now() - (? * interval '1 day'), "
                + "now() - (? * interval '1 day'))", key, daysOld, daysOld);
    }

    private List<String> remaining() {
        return jdbc.queryForList("select dedup_key from device_dead_letters where dedup_key like 'retention-%'",
                String.class);
    }
}
