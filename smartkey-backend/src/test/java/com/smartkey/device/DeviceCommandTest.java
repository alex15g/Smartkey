package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;

class DeviceCommandTest {

    private static final Instant NOW = Instant.parse("2026-11-12T10:00:00Z");

    private DeviceCommand newCommand() {
        KeyBox box = new KeyBox(UUID.randomUUID(), "box-1", "main box", NOW);
        return new DeviceCommand(UUID.randomUUID(), box, 1, CommandType.UNLOCK, "{}", NOW, NOW.plusSeconds(30));
    }

    @Test
    void startsPending() {
        DeviceCommand command = newCommand();

        assertThat(command.getStatus()).isEqualTo(CommandStatus.PENDING);
        assertThat(command.getAttempts()).isZero();
        assertThat(command.getDeviceId()).isEqualTo("box-1");
    }

    @Test
    void expiresExactlyAtTheLimit() {
        DeviceCommand command = newCommand();

        assertThat(command.isExpiredAt(NOW.plusSeconds(29))).isFalse();
        assertThat(command.isExpiredAt(NOW.plusSeconds(30))).isTrue();
    }

    @Test
    void sendingCountsTheAttempt() {
        DeviceCommand command = newCommand();

        command.markSent(NOW);

        assertThat(command.getStatus()).isEqualTo(CommandStatus.SENT);
        assertThat(command.getAttempts()).isEqualTo(1);
        assertThat(command.getSentAt()).isEqualTo(NOW);
    }

    @Test
    void requeueGoesBackToPendingUntilTheAttemptsAreUsed() {
        DeviceCommand command = newCommand();

        command.markSent(NOW);
        command.requeue(2);
        assertThat(command.getStatus()).isEqualTo(CommandStatus.PENDING);

        command.markSent(NOW);
        command.requeue(2);
        assertThat(command.getStatus()).isEqualTo(CommandStatus.FAILED);
        assertThat(command.isTerminal()).isTrue();
    }

    @Test
    void failedPublishStaysPendingThenFails() {
        DeviceCommand command = newCommand();

        command.publishFailed(2);
        assertThat(command.getStatus()).isEqualTo(CommandStatus.PENDING);

        command.publishFailed(2);
        assertThat(command.getStatus()).isEqualTo(CommandStatus.FAILED);
    }

    @Test
    void ackAndRejectAreFinal() {
        DeviceCommand acked = newCommand();
        acked.acknowledge(NOW);
        DeviceCommand rejected = newCommand();
        rejected.reject(NOW);

        assertThat(acked.isTerminal()).isTrue();
        assertThat(acked.getAckedAt()).isEqualTo(NOW);
        assertThat(rejected.getStatus()).isEqualTo(CommandStatus.REJECTED);
    }

    @Test
    void onlyTheRightEventsRaiseAlerts() {
        assertThat(EventType.TAMPER.isAlert()).isTrue();
        assertThat(EventType.UNAUTHORIZED_DOOR_OPEN.isAlert()).isTrue();
        assertThat(EventType.DEVICE_OFFLINE.isAlert()).isTrue();
        assertThat(EventType.DOOR_OPENED.isAlert()).isFalse();
        assertThat(EventType.KEY_REMOVED.isAlert()).isFalse();
        assertThat(EventType.DEVICE_ONLINE.isAlert()).isFalse();
    }
}
