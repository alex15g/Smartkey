package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartkey.access.domain.AccessPhase;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DeviceCommandRepository;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.protocol.AckMessage;
import com.smartkey.device.protocol.AckStatus;
import com.smartkey.device.protocol.CommandMessage;

//the outbox: enqueue only works inside a business transaction, so the command and the change commit together
@Service
public class CommandService {

    private static final Logger log = LoggerFactory.getLogger(CommandService.class);

    private final DeviceCommandRepository commands;
    private final DeviceProperties properties;
    private final ObjectMapper mapper;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CommandService(DeviceCommandRepository commands, DeviceProperties properties, ObjectMapper mapper,
                          ApplicationEventPublisher events, Clock clock) {
        this.commands = commands;
        this.properties = properties;
        this.mapper = mapper;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceCommand enqueueUnlock(KeyBox box, int slot, AccessPhase phase) {
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        Instant expiresAt = now.plus(properties.unlockTtl());
        return save(box, slot, CommandType.UNLOCK, CommandMessage.unlock(id, slot, phase, now, expiresAt), now, expiresAt);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceCommand enqueueDeny(KeyBox box, int slot, String reason) {
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        Instant expiresAt = now.plus(properties.unlockTtl());
        return save(box, slot, CommandType.DENY, CommandMessage.deny(id, slot, reason, now, expiresAt), now, expiresAt);
    }

    //the ack is idempotent, an old or repeated ack changes nothing
    @Transactional
    public void onAck(String deviceId, AckMessage ack) {
        commands.findByIdForUpdate(ack.commandId()).ifPresentOrElse(command -> {
            if (!command.getDeviceId().equals(deviceId)) {
                log.warn("ack from {} does not match command {}", deviceId, command.getId());
                return;
            }
            if (command.isTerminal()) {
                return;
            }
            Instant now = clock.instant();
            if (command.isExpiredAt(now)) {
                command.expire();
                return;
            }
            if (ack.status() == AckStatus.OK) {
                command.acknowledge(now);
            } else {
                command.reject(now);
                log.warn("command {} was rejected by the box", command.getId());
            }
        }, () -> log.warn("ack for unknown command {}", ack.commandId()));
    }

    private DeviceCommand save(KeyBox box, int slot, CommandType type, CommandMessage message,
                               Instant now, Instant expiresAt) {
        DeviceCommand command = new DeviceCommand(message.commandId(), box, slot, type, toJson(message), now, expiresAt);
        commands.save(command);
        events.publishEvent(new CommandQueuedEvent());
        return command;
    }

    private String toJson(CommandMessage message) {
        try {
            return mapper.writeValueAsString(message);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("could not write the command", ex);
        }
    }
}
