package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxMode;

//the newest mode information wins, whether it comes from a mode change or from a heartbeat
class KeyBoxModeTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");

    @Test
    void anOlderHeartbeatKeepsTheNewerModeChange() {
        KeyBox box = new KeyBox(UUID.randomUUID(), "box-1", "main box", NOW);
        assertThat(box.changeMode(KeyBoxMode.DEGRADED, NOW)).isTrue();

        box.heartbeat(NOW.plusSeconds(5), "1.0.0", KeyBoxMode.ONLINE, NOW.minusSeconds(10));

        assertThat(box.getMode()).isEqualTo(KeyBoxMode.DEGRADED);
        assertThat(box.getModeChangedAt()).isEqualTo(NOW);
        assertThat(box.isOnline()).isTrue();
        assertThat(box.getFirmwareVersion()).isEqualTo("1.0.0");
    }

    @Test
    void aNewerHeartbeatWinsAndAnEqualTimeIsAccepted() {
        KeyBox box = new KeyBox(UUID.randomUUID(), "box-1", "main box", NOW);
        box.changeMode(KeyBoxMode.DEGRADED, NOW);

        box.heartbeat(NOW, null, KeyBoxMode.ONLINE, NOW);
        assertThat(box.getMode()).isEqualTo(KeyBoxMode.ONLINE);

        assertThat(box.changeMode(KeyBoxMode.DEGRADED, NOW.minusSeconds(1))).isFalse();
        assertThat(box.getMode()).isEqualTo(KeyBoxMode.ONLINE);
    }

    @Test
    void aHeartbeatWithoutModeChangesNoMode() {
        KeyBox box = new KeyBox(UUID.randomUUID(), "box-1", "main box", NOW);

        box.heartbeat(NOW, null, null, NOW);

        assertThat(box.getMode()).isEqualTo(KeyBoxMode.ONLINE);
        assertThat(box.getModeChangedAt()).isNull();
    }
}
