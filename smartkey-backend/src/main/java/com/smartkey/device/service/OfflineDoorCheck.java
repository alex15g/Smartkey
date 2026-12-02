package com.smartkey.device.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.DeviceEventRepository;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxRepository;

//a door opened while the box was in degraded mode must follow a backup code report of the same slot
//one report justifies one opening, the result does not depend on which of the two messages arrives first
//an opening without a report waits until the box says it is back online (the end of its journal),
//or at most door-match-wait, then the owner gets an unauthorized door alert
@Component
public class OfflineDoorCheck {

    private static final Logger log = LoggerFactory.getLogger(OfflineDoorCheck.class);

    private final DeviceEventRepository events;
    private final KeyBoxRepository boxes;
    private final DeviceEventRecorder recorder;
    private final OfflineCodeProperties properties;
    private final Clock clock;

    public OfflineDoorCheck(DeviceEventRepository events, KeyBoxRepository boxes, DeviceEventRecorder recorder,
                            OfflineCodeProperties properties, Clock clock) {
        this.events = events;
        this.boxes = boxes;
        this.recorder = recorder;
        this.properties = properties;
        this.clock = clock;
    }

    //the door came after the report: take the oldest free report of the window
    @Transactional(propagation = Propagation.MANDATORY)
    public void onDoorOpened(DeviceEvent door) {
        Instant at = door.getOccurredAt();
        List<DeviceEvent> reports = events.findFreeOfflineCodeReports(door.getKeyBoxId(), door.getSlotNumber(),
                at.minus(window()), at);
        if (reports.isEmpty()) {
            door.markOfflinePending();
            return;
        }
        door.matchOfflineCode(reports.get(0).getId());
    }

    //the report came after the door: it justifies the oldest waiting opening of its window
    //the caller holds the row lock of the box
    @Transactional(propagation = Propagation.MANDATORY)
    public void onOfflineCodeReported(DeviceEvent report) {
        Instant at = report.getOccurredAt();
        List<DeviceEvent> doors = events.findPendingDoorOpenings(report.getKeyBoxId(), report.getSlotNumber(),
                at, at.plus(window()));
        if (!doors.isEmpty()) {
            doors.get(0).matchOfflineCode(report.getId());
        }
    }

    //the box sends its mode change to online after the whole journal, so an opening before it has no report
    @Transactional(propagation = Propagation.MANDATORY)
    public void onBackOnline(KeyBox box, Instant onlineAt) {
        KeyBox locked = boxes.findByIdForUpdate(box.getId()).orElse(box);
        events.findPendingDoorOpeningsUntil(locked.getId(), onlineAt).forEach(door -> alert(locked, door));
    }

    //safety net for a box that never says it is back online
    @Transactional
    public void alertOverdue() {
        Instant cutoff = clock.instant().minus(properties.doorMatchWait());
        for (UUID keyBoxId : events.findBoxesWithPendingDoorOpeningsReceivedBefore(cutoff)) {
            boxes.findByIdForUpdate(keyBoxId).ifPresent(box ->
                    events.findPendingDoorOpeningsReceivedBefore(keyBoxId, cutoff).forEach(door -> alert(box, door)));
        }
    }

    private void alert(KeyBox box, DeviceEvent door) {
        door.markOfflineAlerted();
        log.atWarn().addKeyValue("deviceId", box.getDeviceId()).addKeyValue("slot", door.getSlotNumber())
                .log("door opened offline without a backup code");
        recorder.record(box, door.getSlotNumber(), EventType.UNAUTHORIZED_DOOR_OPEN, door.getOccurredAt(),
                DeviceEvent.OFFLINE_DETAIL);
    }

    private Duration window() {
        return properties.doorMatchWindow();
    }
}
