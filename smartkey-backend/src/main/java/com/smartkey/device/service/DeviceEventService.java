package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.DeviceCommandRepository;
import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.DeviceEventRepository;
import com.smartkey.device.domain.DoorState;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxMode;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.domain.KeyState;
import com.smartkey.device.domain.Slot;
import com.smartkey.device.domain.SlotRepository;
import com.smartkey.device.protocol.EventMessage;
import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.reservation.service.ReservationGateway;

//physical events update the slot and the reservation, everything is also kept as history
@Service
public class DeviceEventService {

    private static final Logger log = LoggerFactory.getLogger(DeviceEventService.class);
    //a reconciled snapshot is a known state of the whole slot, older door and key events must not undo it
    static final Set<EventType> KEY_EVENTS = Set.of(EventType.KEY_REMOVED, EventType.KEY_RETURNED,
            EventType.SLOT_STATE_RECONCILED);
    static final Set<EventType> DOOR_EVENTS = Set.of(EventType.DOOR_OPENED, EventType.DOOR_CLOSED,
            EventType.SLOT_STATE_RECONCILED);

    private final MessageDeduplicator deduplicator;
    private final KeyBoxRepository boxes;
    private final SlotRepository slots;
    private final DeviceCommandRepository commands;
    private final DeviceEventRepository events;
    private final ReservationGateway reservations;
    private final CabinGateway cabins;
    private final DeviceEventRecorder recorder;
    private final DeviceProperties properties;
    private final Clock clock;
    private final OfflineCodeService offlineCodes;
    private final OfflineDoorCheck offlineDoors;

    public DeviceEventService(MessageDeduplicator deduplicator, KeyBoxRepository boxes, SlotRepository slots,
                              DeviceCommandRepository commands, DeviceEventRepository events,
                              ReservationGateway reservations,
                              CabinGateway cabins,
                              DeviceEventRecorder recorder, DeviceProperties properties, Clock clock,
                              OfflineCodeService offlineCodes, OfflineDoorCheck offlineDoors) {
        this.offlineCodes = offlineCodes;
        this.offlineDoors = offlineDoors;
        this.deduplicator = deduplicator;
        this.boxes = boxes;
        this.slots = slots;
        this.commands = commands;
        this.events = events;
        this.reservations = reservations;
        this.cabins = cabins;
        this.recorder = recorder;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public void handle(String deviceId, EventMessage event) {
        if (!deduplicator.firstTime(event.messageId())) {
            log.debug("duplicate event {} ignored", event.messageId());
            return;
        }
        Optional<KeyBox> found = boxes.findByDeviceId(deviceId);
        if (found.isEmpty()) {
            log.warn("event from unknown device {}", deviceId);
            return;
        }
        KeyBox box = found.get();
        Instant now = clock.instant();
        Instant occurredAt = event.occurredAt() == null ? now : event.occurredAt();
        box.touch(now);
        if (event.type() == EventType.OFFLINE_CODE_USED) {
            offlineCodes.onOfflineCodeUsed(box, event, occurredAt);
            return;
        }
        if (event.type() == EventType.MODE_CHANGED) {
            recorder.record(box, event.slot(), occurredAt, event);
            changeMode(box, event.detail(), occurredAt);
            return;
        }
        if (event.slot() == null) {
            recorder.record(box, null, occurredAt, event);
            if (requiresSlot(event.type())) warnInvalid(deviceId, event.type(), null, "missing slot");
            return;
        }
        Optional<Slot> foundSlot;
        UUID reservationId = null;
        UUID checkInId = null;
        if (touchesReservation(event.type())) {
            Optional<Slot> candidate = slots.findByKeyBoxIdAndSlotNumber(box.getId(), event.slot());
            if (candidate.isPresent()) {
                UUID cabinId = candidate.get().getCabinId();
                cabins.lockForUpdate(cabinId);
                if (event.type() != EventType.KEY_REMOVED) {
                    reservationId = reservations.lockCheckOutCandidate(cabinId).orElse(null);
                }
                Instant keyRemovedAt = keyRemovedMoment(event.type(), occurredAt, candidate.get());
                if (keyRemovedAt != null) {
                    checkInId = reservations.lockCheckInCandidate(cabinId, keyRemovedAt).orElse(null);
                }
                foundSlot = findSlot(box, event.slot());
            } else {
                foundSlot = Optional.empty();
            }
        } else {
            foundSlot = findSlot(box, event.slot());
        }
        if (foundSlot.isEmpty()) {
            recorder.record(box, event.slot(), occurredAt, event);
            warnInvalid(deviceId, event.type(), event.slot(), "unknown slot");
            return;
        }
        if (isStale(box.getId(), event.slot(), event.type(), occurredAt)) {
            recorder.record(box, event.slot(), occurredAt, event);
            warnInvalid(deviceId, event.type(), event.slot(), "stale event");
            return;
        }
        DeviceEvent recorded = recorder.record(box, event.slot(), occurredAt, event);
        apply(box, foundSlot.get(), recorded, reservationId, checkInId);
    }

    //the moment the key left the box, when this event can be the one that completes the check-in of the opening
    //it is the key event itself or the one stored from the earlier event, the other half must already be known
    private Instant keyRemovedMoment(EventType type, Instant occurredAt, Slot slot) {
        if (slot.getOpeningKind() == null || !slot.getOpeningKind().canCheckIn()) {
            return null;
        }
        if (type == EventType.KEY_REMOVED && slot.getOpeningDoorClosedAt() != null) {
            return occurredAt;
        }
        if (type == EventType.DOOR_CLOSED) {
            return slot.getOpeningKeyRemovedAt();
        }
        return null;
    }

    private void warnInvalid(String deviceId, EventType type, Integer slot, String reason) {
        log.atWarn().addKeyValue("deviceId", deviceId).addKeyValue("eventType", type)
                .addKeyValue("slot", slot).addKeyValue("reason", reason).log("invalid physical event retained");
    }

    private boolean requiresSlot(EventType type) {
        return switch (type) {
            case DOOR_OPENED, DOOR_CLOSED, KEY_REMOVED, KEY_RETURNED, SCAN_REJECTED -> true;
            default -> false;
        };
    }

    //door closed is included because it can complete a check-out
    private boolean touchesReservation(EventType type) {
        return type == EventType.KEY_REMOVED || type == EventType.KEY_RETURNED || type == EventType.DOOR_CLOSED;
    }

    private Optional<Slot> findSlot(KeyBox box, Integer slotNumber) {
        if (slotNumber == null) {
            return Optional.empty();
        }
        return slots.findByKeyBoxIdAndSlotNumberForUpdate(box.getId(), slotNumber);
    }

    //key events are compared with key events and door events with door events
    private boolean isStale(UUID keyBoxId, int slotNumber, EventType type, Instant occurredAt) {
        Set<EventType> category = categoryOf(type);
        if (category.isEmpty()) {
            return false;
        }
        return events.findFirstByKeyBoxIdAndSlotNumberAndTypeInOrderByOccurredAtDesc(keyBoxId, slotNumber, category)
                .map(previous -> previous.getOccurredAt().isAfter(occurredAt)).orElse(false);
    }

    private Set<EventType> categoryOf(EventType type) {
        return switch (type) {
            case KEY_REMOVED, KEY_RETURNED -> KEY_EVENTS;
            case DOOR_OPENED, DOOR_CLOSED -> DOOR_EVENTS;
            default -> Set.of();
        };
    }

    private void apply(KeyBox box, Slot slot, DeviceEvent event, UUID reservationId, UUID checkInId) {
        Instant occurredAt = event.getOccurredAt();
        switch (event.getType()) {
            case DOOR_OPENED -> onDoorOpened(box, slot, event);
            case DOOR_CLOSED -> onDoorClosed(slot, occurredAt, reservationId, checkInId);
            case KEY_REMOVED -> onKeyRemoved(box, slot, occurredAt, checkInId);
            case KEY_RETURNED -> onKeyReturned(slot, occurredAt, reservationId);
            default -> {
                //the other types are only history and alerts
            }
        }
    }

    //a door that opens without a fresh unlock is suspicious
    //in degraded mode the box decides alone, so the opening must follow an offline code report instead
    private void onDoorOpened(KeyBox box, Slot slot, DeviceEvent door) {
        slot.doorOpened();
        slot.openingDoorOpened();
        Instant occurredAt = door.getOccurredAt();
        if (wasDegradedAt(box, occurredAt)) {
            offlineDoors.onDoorOpened(door);
            return;
        }
        Instant since = occurredAt.minus(properties.unlockGrace());
        if (commands.countRecentUnlocks(box.getId(), slot.getSlotNumber(), since) == 0) {
            //an old opening must not turn this forced door into a check-in
            slot.clearOpening();
            recorder.record(box, slot.getSlotNumber(), EventType.UNAUTHORIZED_DOOR_OPEN, occurredAt,
                    "door opened without an unlock command");
        }
    }

    //the box releases a key only behind an open door (waiting door open, then waiting key event)
    //unknown door state is accepted because a box may not have reported its doors yet
    //a door close of the same opening may be processed first, the key then still left the box before it
    private void onKeyRemoved(KeyBox box, Slot slot, Instant occurredAt, UUID checkInId) {
        if (slot.getDoorState() == DoorState.CLOSED && !slot.openingDoorClosedNotBefore(occurredAt)) {
            warnInvalid(box.getDeviceId(), EventType.KEY_REMOVED, slot.getSlotNumber(), "door is closed");
            recorder.record(box, slot.getSlotNumber(), EventType.KEY_STATE_CONFLICT, occurredAt, null);
            return;
        }
        if (slot.getKeyState() == KeyState.WITH_GUEST) {
            warnInvalid(box.getDeviceId(), EventType.KEY_REMOVED, slot.getSlotNumber(), "key is already with the guest");
            return;
        }
        slot.keyRemoved();
        slot.openingKeyRemoved(occurredAt);
        completeCheckInIfReady(slot, checkInId);
    }

    //a stay starts only when one opening shows the key removed and the door closed, the order does not matter
    //an opening of a staff card or of a departure pin never starts a stay
    private void completeCheckInIfReady(Slot slot, UUID checkInId) {
        if (!slot.openingReadyForCheckIn()) {
            return;
        }
        if (checkInId == null || !reservations.markCheckedInReservation(checkInId)) {
            log.info("key removed from slot {} but no confirmed stay is running", slot.getSlotNumber());
        }
        slot.clearOpening();
    }

    private void onKeyReturned(Slot slot, Instant occurredAt, UUID reservationId) {
        if (slot.getKeyState() != KeyState.WITH_GUEST) {
            log.atWarn().addKeyValue("slot", slot.getSlotNumber()).addKeyValue("reason", "key was not with guest")
                    .log("key return ignored");
            return;
        }
        slot.keyReturned();
        completeCheckOutIfReady(slot, occurredAt, reservationId);
    }

    private void onDoorClosed(Slot slot, Instant occurredAt, UUID reservationId, UUID checkInId) {
        slot.doorClosed();
        slot.openingDoorClosed(occurredAt);
        completeCheckOutIfReady(slot, occurredAt, reservationId);
        completeCheckInIfReady(slot, checkInId);
    }

    //a stay ends only when the key is back in the box and the door is closed, in any event order
    //the event that completes the pair gives the real check-out time
    private void completeCheckOutIfReady(Slot slot, Instant occurredAt, UUID reservationId) {
        if (slot.getKeyState() != KeyState.IN_BOX || slot.getDoorState() != DoorState.CLOSED || reservationId == null) {
            return;
        }
        if (!reservations.markCheckedOutReservation(reservationId, occurredAt)) {
            log.info("key is back in slot {} but no stay is waiting for check-out", slot.getSlotNumber());
        }
    }

    //the mode at the moment of the event comes from the mode changes, not from the mode at arrival
    //a box without any mode change in the history falls back to its current mode
    private boolean wasDegradedAt(KeyBox box, Instant at) {
        return events.findModeChangesUpTo(box.getId(), at, PageRequest.of(0, 1)).stream().findFirst()
                .map(change -> KeyBoxMode.DEGRADED.name().equals(change.getDetail()))
                .orElse(box.getMode() == KeyBoxMode.DEGRADED);
    }

    //a late mode change older than the known mode is history only
    private void changeMode(KeyBox box, String detail, Instant occurredAt) {
        KeyBoxMode mode;
        try {
            mode = KeyBoxMode.valueOf(detail);
        } catch (IllegalArgumentException | NullPointerException ex) {
            log.atWarn().addKeyValue("deviceId", box.getDeviceId()).log("invalid mode change ignored");
            return;
        }
        if (!box.changeMode(mode, occurredAt)) {
            log.atInfo().addKeyValue("deviceId", box.getDeviceId()).log("older mode change kept as history only");
        }
        if (mode == KeyBoxMode.ONLINE) {
            offlineDoors.onBackOnline(box, occurredAt);
        }
    }
}
