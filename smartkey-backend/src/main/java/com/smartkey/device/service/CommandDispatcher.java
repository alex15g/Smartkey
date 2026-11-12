package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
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

    public CommandDispatcher(DeviceCommandRepository commands, KeyBoxRepository boxes, CommandPublisher publisher,
                             DeviceEventRecorder recorder, DeviceProperties properties, Clock clock) {
        this.commands = commands;
        this.boxes = boxes;
        this.publisher = publisher;
        this.recorder = recorder;
        this.properties = properties;
        this.clock = clock;
    }

    //own transaction, it also runs right after the commit of the scan
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int dispatchPending() {
        Instant now = clock.instant();
        List<DeviceCommand> batch = commands.lockPending(properties.dispatchBatch());
        int sent = 0;
        for (DeviceCommand command : batch) {
            if (command.isExpiredAt(now)) {
                command.expire();
                continue;
            }
            if (publish(command, now)) {
                sent++;
            }
        }
        return sent;
    }

    //sent commands without ack go back in the queue, or fail when the attempts are used
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int requeueUnacked() {
        Instant now = clock.instant();
        List<DeviceCommand> waiting = commands.lockSentBefore(now.minus(properties.ackTimeout()), properties.dispatchBatch());
        for (DeviceCommand command : waiting) {
            if (command.isExpiredAt(now)) {
                command.expire();
                continue;
            }
            command.requeue(properties.maxAttempts());
            if (command.isTerminal()) {
                reportFailure(command);
            }
        }
        return waiting.size();
    }

    private boolean publish(DeviceCommand command, Instant now) {
        try {
            publisher.publish(Topics.commands(command.getDeviceId()), command.getPayload());
            command.markSent(now);
            return true;
        } catch (PublishFailedException ex) {
            log.warn("command {} not published: {}", command.getId(), ex.getMessage());
            command.publishFailed(properties.maxAttempts());
            if (command.isTerminal()) {
                reportFailure(command);
            }
            return false;
        }
    }

    private void reportFailure(DeviceCommand command) {
        boxes.findById(command.getKeyBoxId()).ifPresent(box -> recorder.record(box, command.getSlotNumber(),
                EventType.COMMAND_FAILED, clock.instant(),
                command.getType() + " " + command.getId() + " failed after " + command.getAttempts() + " attempts"));
    }
}
