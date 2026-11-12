package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.DeviceCommandRepository;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxMode;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.domain.Slot;
import com.smartkey.device.domain.SlotRepository;
import com.smartkey.device.protocol.EventMessage;
import com.smartkey.reservation.service.ReservationGateway;

//physical events update the slot and the reservation, everything is also kept as history
@Service
public class DeviceEventService {

    private static final Logger log = LoggerFactory.getLogger(DeviceEventService.class);

    private final MessageDeduplicator deduplicator;
    private final KeyBoxRepository boxes;
    private final SlotRepository slots;
    private final DeviceCommandRepository commands;
    private final ReservationGateway reservations;
    private final DeviceEventRecorder recorder;
    private final DeviceProperties properties;
    private final Clock clock;

    public DeviceEventService(MessageDeduplicator deduplicator, KeyBoxRepository boxes, SlotRepository slots,
                              DeviceCommandRepository commands, ReservationGateway reservations,
                              DeviceEventRecorder recorder, DeviceProperties properties, Clock clock) {
        this.deduplicator = deduplicator;
        this.boxes = boxes;
        this.slots = slots;
        this.commands = commands;
        this.reservations = reservations;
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
        recorder.record(box, event.slot(), event.type(), occurredAt, event.detail());

        if (event.type() == EventType.MODE_CHANGED) {
            changeMode(box, event.detail());
            return;
        }
        findSlot(box, event.slot()).ifPresent(slot -> apply(box, slot, event.type(), occurredAt));
    }

    private Optional<Slot> findSlot(KeyBox box, Integer slotNumber) {
        if (slotNumber == null) {
            return Optional.empty();
        }
        return slots.findByKeyBoxIdAndSlotNumber(box.getId(), slotNumber);
    }

    private void apply(KeyBox box, Slot slot, EventType type, Instant occurredAt) {
        switch (type) {
            case DOOR_OPENED -> onDoorOpened(box, slot, occurredAt);
            case DOOR_CLOSED -> slot.doorClosed();
            case KEY_REMOVED -> onKeyRemoved(slot, occurredAt);
            case KEY_RETURNED -> onKeyReturned(slot);
            default -> {
                //the other types are only history and alerts
            }
        }
    }

    //a door that opens without a fresh unlock is suspicious, except in degraded mode where the box decides alone
    private void onDoorOpened(KeyBox box, Slot slot, Instant occurredAt) {
        slot.doorOpened();
        if (box.getMode() == KeyBoxMode.DEGRADED) {
            return;
        }
        Instant since = occurredAt.minus(properties.unlockGrace());
        if (commands.countRecentUnlocks(box.getId(), slot.getSlotNumber(), since) == 0) {
            recorder.record(box, slot.getSlotNumber(), EventType.UNAUTHORIZED_DOOR_OPEN, occurredAt,
                    "door opened without an unlock command");
        }
    }

    private void onKeyRemoved(Slot slot, Instant occurredAt) {
        slot.keyRemoved();
        boolean updated = reservations.markCheckedIn(slot.getCabinId(), occurredAt);
        if (!updated) {
            log.info("key removed from slot {} but no confirmed stay is running", slot.getSlotNumber());
        }
    }

    private void onKeyReturned(Slot slot) {
        slot.keyReturned();
        boolean updated = reservations.markCheckedOut(slot.getCabinId());
        if (!updated) {
            log.info("key returned to slot {} but no stay is waiting for check-out", slot.getSlotNumber());
        }
    }

    private void changeMode(KeyBox box, String detail) {
        try {
            box.changeMode(KeyBoxMode.valueOf(detail));
        } catch (IllegalArgumentException | NullPointerException ex) {
            log.warn("mode change with a wrong value from {}: {}", box.getDeviceId(), detail);
        }
    }
}
