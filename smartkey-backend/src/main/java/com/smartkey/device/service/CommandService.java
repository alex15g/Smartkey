package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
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
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.domain.OpeningKind;
import com.smartkey.device.domain.SlotRepository;
import com.smartkey.device.protocol.AckMessage;
import com.smartkey.device.protocol.AckStatus;
import com.smartkey.device.protocol.CommandMessage;
import com.smartkey.device.protocol.SyncCodeEntry;

//the outbox: enqueue only works inside a business transaction, so the command and the change commit together
@Service
public class CommandService {

    private static final Logger log = LoggerFactory.getLogger(CommandService.class);

    private final DeviceCommandRepository commands;
    private final DeviceProperties properties;
    private final ObjectMapper mapper;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final UnlockOutcomes unlockOutcomes;
    private final KeyBoxRepository boxes;
    private final SlotRepository slots;

    public CommandService(DeviceCommandRepository commands, DeviceProperties properties, ObjectMapper mapper,
                          ApplicationEventPublisher events, Clock clock, UnlockOutcomes unlockOutcomes,
                          KeyBoxRepository boxes, SlotRepository slots) {
        this.boxes = boxes;
        this.slots = slots;
        this.commands = commands;
        this.properties = properties;
        this.mapper = mapper;
        this.events = events;
        this.clock = clock;
        this.unlockOutcomes = unlockOutcomes;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceCommand enqueueUnlock(KeyBox box, int slot, AccessPhase phase, UUID accessCodeId) {
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        Instant expiresAt = now.plus(properties.unlockTtl());
        CommandMessage message = CommandMessage.unlock(id, slot, phase, now, expiresAt);
        DeviceCommand command = new DeviceCommand(id, box, slot, CommandType.UNLOCK, toJson(message), now, expiresAt);
        command.linkAccessCode(accessCodeId, phase);
        slots.beginOpening(box.getId(), slot, phase == AccessPhase.ARRIVAL ? OpeningKind.ARRIVAL_PIN
                : OpeningKind.DEPARTURE_PIN);
        return save(command);
    }

    //started by the owner, it is not linked to any guest code
    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceCommand enqueueOwnerUnlock(KeyBox box, int slot) {
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        Instant expiresAt = now.plus(properties.unlockTtl());
        slots.beginOpening(box.getId(), slot, OpeningKind.OWNER);
        return save(box, slot, CommandType.UNLOCK, CommandMessage.ownerUnlock(id, slot, now, expiresAt), now, expiresAt);
    }

    //caused by an accepted staff card, like the owner unlock it is not linked to any guest code
    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceCommand enqueueStaffUnlock(KeyBox box, int slot) {
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        Instant expiresAt = now.plus(properties.unlockTtl());
        slots.beginOpening(box.getId(), slot, OpeningKind.STAFF_CARD);
        return save(box, slot, CommandType.UNLOCK, CommandMessage.staffUnlock(id, slot, now, expiresAt), now, expiresAt);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceCommand enqueueDeny(KeyBox box, int slot, String reason) {
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        Instant expiresAt = now.plus(properties.unlockTtl());
        return save(box, slot, CommandType.DENY, CommandMessage.deny(id, slot, reason, now, expiresAt), now, expiresAt);
    }

    //the whole live code list of the box, it has the same ttl as an unlock because a late sync is simply sent again
    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceCommand enqueueSyncCodes(KeyBox box, long version, List<SyncCodeEntry> entries) {
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        Instant expiresAt = now.plus(properties.unlockTtl());
        DeviceCommand command = new DeviceCommand(id, box, null, CommandType.SYNC_CODES,
                toJson(CommandMessage.syncCodes(id, version, entries, now, expiresAt)), now, expiresAt);
        command.linkSyncVersion(version);
        return save(command);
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
                //a late ok cannot revive the command, a late rejection still proves the door stayed locked
                command.expire();
                if (ack.status() == AckStatus.REJECTED) {
                    unlockOutcomes.rejected(command);
                }
                return;
            }
            if (ack.status() == AckStatus.OK) {
                command.acknowledge(now);
                if (command.getType() == CommandType.SYNC_CODES && command.getSyncVersion() != null) {
                    boxes.findByIdForUpdate(command.getKeyBoxId())
                            .ifPresent(box -> box.markCodesSynced(command.getSyncVersion(), now));
                }
            } else {
                command.reject(now);
                unlockOutcomes.rejected(command);
                log.warn("command {} was rejected by the box", command.getId());
            }
        }, () -> log.warn("ack for unknown command {}", ack.commandId()));
    }

    private DeviceCommand save(KeyBox box, int slot, CommandType type, CommandMessage message,
                               Instant now, Instant expiresAt) {
        return save(new DeviceCommand(message.commandId(), box, slot, type, toJson(message), now, expiresAt));
    }

    private DeviceCommand save(DeviceCommand command) {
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
