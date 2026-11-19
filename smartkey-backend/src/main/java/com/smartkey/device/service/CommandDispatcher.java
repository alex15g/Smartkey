package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DeviceCommandRepository;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.protocol.Topics;

//reads the outbox and hands the commands to the publisher
@Service
public class CommandDispatcher {

    private static final Logger log = LoggerFactory.getLogger(CommandDispatcher.class);

    private final DeviceCommandRepository commands;
    private final KeyBoxRepository boxes;
    private final CommandPublisher publisher;
    private final DeviceEventRecorder recorder;
    private final DeviceProperties properties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final UnlockOutcomes unlockOutcomes;

    public CommandDispatcher(DeviceCommandRepository commands, KeyBoxRepository boxes, CommandPublisher publisher,
                             DeviceEventRecorder recorder, DeviceProperties properties, Clock clock,
                             PlatformTransactionManager transactionManager, UnlockOutcomes unlockOutcomes) {
        this.unlockOutcomes = unlockOutcomes;
        this.commands = commands;
        this.boxes = boxes;
        this.publisher = publisher;
        this.recorder = recorder;
        this.properties = properties;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    //own transaction, it also runs right after the commit of the scan
    public int dispatchPending() {
        int sent = 0;
        int handled = 0;
        while (handled < properties.dispatchBatch()) {
            Optional<PublishAttempt> attempt = claimNext();
            if (attempt.isEmpty()) break;
            handled++;
            if (publish(attempt.get())) sent++;
        }
        return sent;
    }

    private Optional<PublishAttempt> claimNext() {
        return transactionTemplate.execute(status -> {
            List<DeviceCommand> pending = commands.lockPending(1);
            if (pending.isEmpty()) return Optional.empty();
            DeviceCommand command = pending.get(0);
            Instant now = clock.instant();
            if (command.isExpiredAt(now)) {
                command.expire();
                unlockOutcomes.expired(command, command.getAttempts());
                return Optional.of(PublishAttempt.skipped());
            }
            if (command.getAttempts() >= properties.maxAttempts()) {
                command.fail();
                reportFailure(command);
                return Optional.of(PublishAttempt.skipped());
            }
            command.markPublishAttempt(now);
            return Optional.of(new PublishAttempt(command.getId(), command.getDeviceId(), command.getPayload(),
                    command.getExpiresAt()));
        });
    }

    //sent commands without ack go back in the queue, or fail when the attempts are used
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int requeueUnacked() {
        Instant now = clock.instant();
        List<DeviceCommand> waiting = commands.lockSentBefore(now.minus(properties.ackTimeout()), properties.dispatchBatch());
        for (DeviceCommand command : waiting) {
            if (command.getAttempts() >= properties.maxAttempts()) {
                command.fail();
                reportFailure(command);
                continue;
            }
            if (command.isExpiredAt(now)) {
                command.expire();
                unlockOutcomes.expired(command, command.getAttempts());
                continue;
            }
            command.requeue(properties.maxAttempts());
            if (command.isTerminal()) {
                reportFailure(command);
            }
        }
        return waiting.size();
    }

    private boolean publish(PublishAttempt attempt) {
        if (attempt.id() == null) return false;
        if (!attempt.expiresAt().isAfter(clock.instant())) {
            //this attempt was counted but its publish call never started
            transactionTemplate.executeWithoutResult(status -> commands.findById(attempt.id())
                    .filter(command -> !command.isTerminal()).ifPresent(command -> {
                        command.expire();
                        unlockOutcomes.expired(command, command.getAttempts() - 1);
                    }));
            return false;
        }
        try {
            publisher.publish(Topics.commands(attempt.deviceId()), attempt.payload());
            transactionTemplate.executeWithoutResult(status -> commands.findById(attempt.id())
                    .ifPresent(command -> command.markPublished(clock.instant())));
            return true;
        } catch (RuntimeException ex) {
            transactionTemplate.executeWithoutResult(status -> commands.findById(attempt.id())
                    .filter(command -> !command.isTerminal())
                    .ifPresent(command -> command.markPublishFailure("PUBLISH_FAILED_OR_UNCERTAIN")));
            log.warn("command publish result is uncertain for {}", attempt.id());
            return false;
        }
    }

    private record PublishAttempt(java.util.UUID id, String deviceId, String payload, Instant expiresAt) {
        private static PublishAttempt skipped() {
            return new PublishAttempt(null, null, null, null);
        }
    }

    private void reportFailure(DeviceCommand command) {
        boxes.findById(command.getKeyBoxId()).ifPresent(box -> recorder.record(box, command.getSlotNumber(),
                EventType.COMMAND_FAILED, clock.instant(),
                command.getType() + " " + command.getId() + " failed after " + command.getAttempts() + " attempts"));
    }
}
