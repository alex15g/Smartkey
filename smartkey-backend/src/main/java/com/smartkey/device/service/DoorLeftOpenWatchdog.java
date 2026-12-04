package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.DeviceEventRepository;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxMode;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.domain.Slot;
import com.smartkey.device.domain.SlotRepository;

//a door that stays open longer than the limit alerts the owner once, the episode ends with the next door close
//a box that is offline or in degraded mode is skipped, its door state may be old
@Service
public class DoorLeftOpenWatchdog {

    private static final Set<EventType> DOOR_EVENTS = Set.of(EventType.DOOR_OPENED, EventType.DOOR_CLOSED);

    private final SlotRepository slots;
    private final KeyBoxRepository boxes;
    private final DeviceEventRepository events;
    private final DeviceEventRecorder recorder;
    private final DoorAlertProperties properties;
    private final Clock clock;

    public DoorLeftOpenWatchdog(SlotRepository slots, KeyBoxRepository boxes, DeviceEventRepository events,
                                DeviceEventRecorder recorder, DoorAlertProperties properties, Clock clock) {
        this.slots = slots;
        this.boxes = boxes;
        this.events = events;
        this.recorder = recorder;
        this.properties = properties;
        this.clock = clock;
    }

    //the scheduler entry point, the inner call does not pass the proxy so the transaction starts here
    @Transactional
    public int alertDoorsLeftOpen() {
        return alertDoorsLeftOpen(clock.instant());
    }

    @Transactional
    public int alertDoorsLeftOpen(Instant now) {
        Instant openedBefore = now.minus(properties.openLimit());
        int alerted = 0;
        for (Slot slot : slots.findOpenOnOnlineBoxes()) {
            //the row lock keeps the check away from the event that closes the door
            KeyBox box = boxes.findByIdForUpdate(slot.getKeyBoxId()).orElse(null);
            if (box == null || !box.isOnline() || box.getMode() != KeyBoxMode.ONLINE) {
                continue;
            }
            DeviceEvent lastDoorEvent = events.findFirstByKeyBoxIdAndSlotNumberAndTypeInOrderByOccurredAtDesc(
                    box.getId(), slot.getSlotNumber(), DOOR_EVENTS).orElse(null);
            if (lastDoorEvent == null || lastDoorEvent.getType() != EventType.DOOR_OPENED
                    || lastDoorEvent.getOccurredAt().isAfter(openedBefore)) {
                continue;
            }
            Instant openedAt = lastDoorEvent.getOccurredAt();
            if (events.existsByKeyBoxIdAndSlotNumberAndTypeAndOccurredAtGreaterThanEqual(
                    box.getId(), slot.getSlotNumber(), EventType.DOOR_LEFT_OPEN, openedAt)) {
                continue;
            }
            //the alert carries the moment the limit was crossed, so a later opening is always newer than it
            recorder.record(box, slot.getSlotNumber(), EventType.DOOR_LEFT_OPEN,
                    openedAt.plus(properties.openLimit()), null);
            alerted++;
        }
        return alerted;
    }
}
