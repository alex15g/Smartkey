package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DeviceCommandRepository;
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

    private final KeyBoxRepository boxes;
    private final SlotRepository slots;
    private final DeviceEventRepository events;
    private final DeviceCommandRepository commands;
    private final CabinGateway cabins;
    private final Clock clock;

    private final DeviceCredentialService credentials;
    private final OwnerAuditService audit;

    public KeyBoxService(KeyBoxRepository boxes, SlotRepository slots, DeviceEventRepository events,
                         DeviceCommandRepository commands, CabinGateway cabins, Clock clock,
                         DeviceCredentialService credentials, OwnerAuditService audit) {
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
