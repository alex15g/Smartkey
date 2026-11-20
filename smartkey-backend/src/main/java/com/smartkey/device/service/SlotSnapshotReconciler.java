package com.smartkey.device.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.smartkey.device.domain.DeviceEventRepository;
import com.smartkey.device.domain.DoorState;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyState;
import com.smartkey.device.domain.Slot;
import com.smartkey.device.domain.SlotRepository;
import com.smartkey.device.protocol.SlotSnapshot;

//applies the sensor snapshot sent with the status at connect, it never changes a reservation
//runs inside the transaction of the status handler
@Component
public class SlotSnapshotReconciler {

    static final int MAX_SLOTS = 64;

    private static final Logger log = LoggerFactory.getLogger(SlotSnapshotReconciler.class);

    private final SlotRepository slots;
    private final DeviceEventRepository events;
    private final DeviceEventRecorder recorder;
    private final DeviceProperties properties;
    private final Clock clock;

    public SlotSnapshotReconciler(SlotRepository slots, DeviceEventRepository events, DeviceEventRecorder recorder,
                                  DeviceProperties properties, Clock clock) {
        this.slots = slots;
        this.events = events;
        this.recorder = recorder;
        this.properties = properties;
        this.clock = clock;
    }

    public void reconcile(KeyBox box, Instant at, List<SlotSnapshot> snapshot) {
        if (snapshot == null) {
            return;
        }
        if (at == null || !isFresh(at)) {
            warn(box, null, "snapshot without a fresh timestamp");
            return;
        }
        if (snapshot.size() > MAX_SLOTS) {
            warn(box, null, "snapshot too large");
            return;
        }
        //one entry per slot, locked in slot order so two handlers never wait on each other
        List<SlotSnapshot> entries = snapshot.stream()
                .filter(Objects::nonNull)
                .filter(entry -> entry.slot() != null)
                .sorted(Comparator.comparing(SlotSnapshot::slot))
                .toList();
        Integer previous = null;
        for (SlotSnapshot entry : entries) {
            if (entry.slot().equals(previous)) {
                continue;
            }
            previous = entry.slot();
            slots.findByKeyBoxIdAndSlotNumberForUpdate(box.getId(), entry.slot()).ifPresentOrElse(
                    slot -> reconcileSlot(box, slot, entry, at),
                    () -> warn(box, entry.slot(), "unknown slot in snapshot"));
        }
    }

    //the box clock is not trusted, a retained snapshot from long ago must not overwrite newer knowledge
    private boolean isFresh(Instant at) {
        Duration distance = Duration.between(at, clock.instant()).abs();
        return distance.compareTo(properties.heartbeatTimeout()) <= 0;
    }

    private void reconcileSlot(KeyBox box, Slot slot, SlotSnapshot entry, Instant at) {
        boolean doorCorrected = false;
        if (entry.doorOpen() != null && !hasNewerEvent(box, slot, DeviceEventService.DOOR_EVENTS, at)) {
            doorCorrected = reconcileDoor(slot, entry.doorOpen() ? DoorState.OPEN : DoorState.CLOSED);
        }
        boolean keyCorrected = false;
        if (entry.keyPresent() != null && !hasNewerEvent(box, slot, DeviceEventService.KEY_EVENTS, at)) {
            keyCorrected = reconcileKey(slot, entry.keyPresent() ? KeyState.IN_BOX : KeyState.WITH_GUEST);
        }
        if (doorCorrected || keyCorrected) {
            log.atWarn().addKeyValue("deviceId", box.getDeviceId()).addKeyValue("slot", slot.getSlotNumber())
                    .addKeyValue("door", doorCorrected).addKeyValue("key", keyCorrected)
                    .log("slot state corrected from the sensor snapshot");
            recorder.record(box, slot.getSlotNumber(), EventType.SLOT_STATE_RECONCILED, at, null);
        }
    }

    private boolean hasNewerEvent(KeyBox box, Slot slot, Set<EventType> category, Instant at) {
        return events.findFirstByKeyBoxIdAndSlotNumberAndTypeInOrderByOccurredAtDesc(box.getId(),
                slot.getSlotNumber(), category).map(latest -> latest.getOccurredAt().isAfter(at)).orElse(false);
    }

    //true only when a known state was wrong, learning an unknown state is not a discrepancy
    private boolean reconcileDoor(Slot slot, DoorState reported) {
        DoorState stored = slot.getDoorState();
        if (stored == reported) {
            return false;
        }
        slot.reconcileDoor(reported);
        return stored != DoorState.UNKNOWN;
    }

    private boolean reconcileKey(Slot slot, KeyState reported) {
        KeyState stored = slot.getKeyState();
        if (stored == reported) {
            return false;
        }
        slot.reconcileKey(reported);
        return stored != KeyState.UNKNOWN;
    }

    private void warn(KeyBox box, Integer slot, String reason) {
        log.atWarn().addKeyValue("deviceId", box.getDeviceId()).addKeyValue("slot", slot)
                .addKeyValue("reason", reason).log("sensor snapshot ignored");
    }
}
