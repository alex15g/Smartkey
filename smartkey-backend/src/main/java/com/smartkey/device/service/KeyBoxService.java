package com.smartkey.device.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DeviceCommandRepository;
import com.smartkey.device.domain.DoorState;
import com.smartkey.device.domain.KeyBoxMode;
import com.smartkey.security.ratelimit.RateLimitService;
import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.DeviceEventRepository;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.domain.Slot;
import com.smartkey.device.domain.SlotRepository;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.device.domain.EventType;
import com.smartkey.owner.OwnerAuditService;

//what the owner does with the boxes: register, assign cabins to slots, look at the history
@Service
public class KeyBoxService {

    private static final int MAX_HISTORY = 200;
    private static final int MIN_REASON_LENGTH = 5;
    private static final String REMOTE_UNLOCK_SCOPE = "remote-unlock";
    private static final int REMOTE_UNLOCK_MAX = 5;
    private static final Duration REMOTE_UNLOCK_WINDOW = Duration.ofMinutes(5);
    private static final Set<CommandStatus> IN_FLIGHT = EnumSet.of(CommandStatus.PENDING, CommandStatus.SENT);

    private final KeyBoxRepository boxes;
    private final SlotRepository slots;
    private final DeviceEventRepository events;
    private final DeviceCommandRepository commands;
    private final CabinGateway cabins;
    private final Clock clock;

    private final DeviceCredentialService credentials;
    private final OwnerAuditService audit;
    private final CommandService commandService;
    private final RateLimitService rateLimit;
    private final DeviceProperties deviceProperties;

    public KeyBoxService(KeyBoxRepository boxes, SlotRepository slots, DeviceEventRepository events,
                         DeviceCommandRepository commands, CabinGateway cabins, Clock clock,
                         DeviceCredentialService credentials, OwnerAuditService audit,
                         CommandService commandService, RateLimitService rateLimit,
                         DeviceProperties deviceProperties) {
        this.commandService = commandService;
        this.rateLimit = rateLimit;
        this.deviceProperties = deviceProperties;
        this.boxes = boxes;
        this.slots = slots;
        this.events = events;
        this.commands = commands;
        this.cabins = cabins;
        this.clock = clock;
        this.credentials = credentials;
        this.audit = audit;
    }

    @Transactional
    public KeyBoxView register(UUID ownerId, String deviceId, String name) {
        if (boxes.existsByDeviceId(deviceId)) {
            throw new ConflictException("a key box with this device id already exists");
        }
        try {
            KeyBox box = boxes.saveAndFlush(new KeyBox(ownerId, deviceId, name, clock.instant()));
            credentials.createPending(box);
            audit.record(ownerId, "KEY_BOX_REGISTERED", "KEY_BOX", box.getId(), "registered");
            return new KeyBoxView(box, List.of());
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("a key box with this device id already exists");
        }
    }

    @Transactional
    public KeyBoxView assignCabin(UUID ownerId, UUID keyBoxId, int slotNumber, UUID cabinId) {
        KeyBox box = requireOwned(keyBoxId, ownerId);
        cabins.requireOwnedBy(cabinId, ownerId);
        if (slots.existsByCabinId(cabinId)) {
            throw new ConflictException("the cabin already has a slot");
        }
        if (slots.findByKeyBoxIdAndSlotNumber(box.getId(), slotNumber).isPresent()) {
            throw new ConflictException("the slot is already used");
        }
        try {
            slots.saveAndFlush(new Slot(box.getId(), slotNumber, cabinId));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("the slot or the cabin is already assigned");
        }
        audit.record(ownerId, "KEY_BOX_SLOT_ASSIGNED", "KEY_BOX", box.getId(),
                "slot=" + slotNumber + " cabin=" + cabinId);
        return new KeyBoxView(box, slots.findByKeyBoxIdOrderBySlotNumber(box.getId()));
    }

    //the owner opens one compartment from the portal, only for a box that is alive and in normal mode
    //the slot row is locked, so two clicks at the same time cannot both pass the in-flight check
    @Transactional
    public DeviceCommand remoteUnlock(UUID ownerId, UUID keyBoxId, int slotNumber, String reason) {
        KeyBox box = requireOwned(keyBoxId, ownerId);
        Slot slot = slots.findByKeyBoxIdAndSlotNumberForUpdate(box.getId(), slotNumber)
                .orElseThrow(() -> new NotFoundException("slot not found: " + slotNumber));
        String cleanReason = reason == null ? "" : reason.trim();
        if (cleanReason.length() < MIN_REASON_LENGTH) {
            throw new IllegalArgumentException("the reason must have at least " + MIN_REASON_LENGTH + " characters");
        }
        rateLimit.check(REMOTE_UNLOCK_SCOPE, ownerId.toString(), REMOTE_UNLOCK_MAX, REMOTE_UNLOCK_WINDOW);
        requireSafeToUnlock(box, slot);
        DeviceCommand command = commandService.enqueueOwnerUnlock(box, slotNumber);
        audit.record(ownerId, "REMOTE_UNLOCK_REQUESTED", "KEY_BOX", box.getId(),
                "slot=" + slotNumber + " command=" + command.getId() + " reason=" + cleanReason);
        return command;
    }

    //in any uncertain state the compartment stays locked
    private void requireSafeToUnlock(KeyBox box, Slot slot) {
        Instant now = clock.instant();
        boolean fresh = box.getLastSeenAt() != null
                && box.getLastSeenAt().isAfter(now.minus(deviceProperties.heartbeatTimeout()));
        if (!box.isOnline() || !fresh) {
            throw new ConflictException("the key box is offline");
        }
        if (box.getMode() != KeyBoxMode.ONLINE) {
            throw new ConflictException("the key box is not in normal mode");
        }
        if (slot.getDoorState() == DoorState.OPEN) {
            throw new ConflictException("the door of the slot is already open");
        }
        if (commands.existsByKeyBoxIdAndSlotNumberAndTypeAndStatusIn(box.getId(), slot.getSlotNumber(),
                CommandType.UNLOCK, IN_FLIGHT)) {
            throw new ConflictException("an unlock for this slot is already in progress");
        }
    }

    @Transactional(readOnly = true)
    public List<KeyBoxView> list(UUID ownerId) {
        List<KeyBox> owned = boxes.findByOwnerIdOrderByCreatedAtDesc(ownerId);
        Function<Slot, UUID> byBox = Slot::getKeyBoxId;
        var slotsByBox = slots.findByKeyBoxIdInOrderBySlotNumber(owned.stream().map(KeyBox::getId).toList())
                .stream().collect(Collectors.groupingBy(byBox));
        return owned.stream()
                .map(box -> new KeyBoxView(box, slotsByBox.getOrDefault(box.getId(), List.of())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<DeviceEvent> events(UUID ownerId, UUID keyBoxId, int limit) {
        requireOwned(keyBoxId, ownerId);
        return events.findByKeyBoxIdOrderByOccurredAtDesc(keyBoxId, PageRequest.of(0, clamp(limit)));
    }

    @Transactional(readOnly = true)
    public List<DeviceEvent> events(UUID ownerId, UUID keyBoxId, int limit, Instant beforeAt,
                                    UUID beforeId, boolean alertsOnly) {
        requireOwned(keyBoxId, ownerId);
        if ((beforeAt == null) != (beforeId == null)) {
            throw new BusinessRuleException("beforeAt and beforeId must be provided together");
        }
        var pageable = PageRequest.of(0, clamp(limit));
        if (alertsOnly) {
            var alertTypes = java.util.Arrays.stream(EventType.values()).filter(EventType::isAlert).toList();
            return beforeAt == null ? events.findAlerts(keyBoxId, alertTypes, pageable)
                    : events.findAlertsBefore(keyBoxId, alertTypes, beforeAt, beforeId, pageable);
        }
        return beforeAt == null ? events.findByKeyBoxIdOrderByOccurredAtDescIdDesc(keyBoxId, pageable)
                : events.findPageBefore(keyBoxId, beforeAt, beforeId, pageable);
    }

    @Transactional(readOnly = true)
    public List<DeviceCommand> commands(UUID ownerId, UUID keyBoxId, int limit) {
        requireOwned(keyBoxId, ownerId);
        return commands.findByKeyBoxIdOrderByCreatedAtDesc(keyBoxId, PageRequest.of(0, clamp(limit)));
    }

    //a box of another owner looks like a box that does not exist
    private KeyBox requireOwned(UUID keyBoxId, UUID ownerId) {
        return boxes.findByIdAndOwnerId(keyBoxId, ownerId)
                .orElseThrow(() -> new NotFoundException("key box not found: " + keyBoxId));
    }

    private int clamp(int limit) {
        return Math.max(1, Math.min(limit, MAX_HISTORY));
    }
}
