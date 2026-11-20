package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.smartkey.access.domain.AccessPhase;
import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DeviceCommandRepository;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.service.CommandDispatcher;
import com.smartkey.device.service.CommandPublisher;
import com.smartkey.device.service.DeviceEventRecorder;
import com.smartkey.device.service.DeviceProperties;
import com.smartkey.device.service.UnlockOutcomes;

//the ttl can end between claiming a command and calling the broker, this window is not reachable with a real clock
class CommandDispatcherExpiryTest {

    private final Instant claimedAt = Instant.parse("2027-01-01T10:00:00Z");

    @Test
    void unlockThatExpiresBeforeItsFirstPublishCallCountsAsNeverSent() {
        DeviceCommand command = unlock(claimedAt.plusMillis(500));
        Fixture fixture = new Fixture(command, claimedAt, claimedAt.plusSeconds(1));

        assertThat(fixture.dispatcher.dispatchPending()).isZero();

        assertThat(command.getStatus()).isEqualTo(CommandStatus.EXPIRED);
        assertThat(command.getAttempts()).isEqualTo(1);
        verify(fixture.publisher, never()).publish(anyString(), anyString());
        //the attempt was counted for the claim, but no publish call ever started
        verify(fixture.outcomes).expired(command, 0);
    }

    @Test
    void retryThatExpiresBeforeItsPublishCallStaysUncertain() {
        DeviceCommand command = unlock(claimedAt.plusMillis(500));
        //an earlier attempt already went to the broker, the box may have unlocked
        command.markPublishAttempt(claimedAt.minusSeconds(15));
        command.markPublished(claimedAt.minusSeconds(15));
        command.requeue(5);
        Fixture fixture = new Fixture(command, claimedAt, claimedAt.plusSeconds(1));

        fixture.dispatcher.dispatchPending();

        assertThat(command.getStatus()).isEqualTo(CommandStatus.EXPIRED);
        verify(fixture.outcomes).expired(command, 1);
    }

    private DeviceCommand unlock(Instant expiresAt) {
        KeyBox box = mock(KeyBox.class);
        when(box.getId()).thenReturn(UUID.randomUUID());
        when(box.getDeviceId()).thenReturn("box-1");
        DeviceCommand command = new DeviceCommand(UUID.randomUUID(), box, 1, CommandType.UNLOCK, "{}",
                claimedAt.minusSeconds(60), expiresAt);
        command.linkAccessCode(UUID.randomUUID(), AccessPhase.ARRIVAL);
        return command;
    }

    private static final class Fixture {
        final CommandPublisher publisher = mock(CommandPublisher.class);
        final UnlockOutcomes outcomes = mock(UnlockOutcomes.class);
        final CommandDispatcher dispatcher;

        Fixture(DeviceCommand command, Instant claimTime, Instant publishTime) {
            DeviceCommandRepository commands = mock(DeviceCommandRepository.class);
            when(commands.lockPending(anyInt())).thenReturn(List.of(command), List.of());
            when(commands.findById(command.getId())).thenReturn(Optional.of(command));
            Clock clock = mock(Clock.class);
            when(clock.instant()).thenReturn(claimTime, publishTime);
            PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
            when(transactions.getTransaction(org.mockito.ArgumentMatchers.any())).thenReturn(new SimpleTransactionStatus());
            DeviceProperties properties = new DeviceProperties(Duration.ofSeconds(90), Duration.ofSeconds(15), 5,
                    Duration.ofSeconds(90), Duration.ofMinutes(2), 20, Duration.ofDays(7), Duration.ofDays(30),
                    Duration.ofDays(90));
            dispatcher = new CommandDispatcher(commands, mock(KeyBoxRepository.class), publisher,
                    mock(DeviceEventRecorder.class), properties, clock, transactions, outcomes);
        }
    }
}
