package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.protocol.StatusMessage;

//heartbeat and last will, the status is idempotent so it needs no deduplication
@Service
public class DeviceStatusService {

    private static final Logger log = LoggerFactory.getLogger(DeviceStatusService.class);

    private final KeyBoxRepository boxes;
    private final DeviceEventRecorder recorder;
    private final Clock clock;
    private final CodeSyncService codeSync;
    private final SlotSnapshotReconciler snapshots;
    private final ApplicationEventPublisher events;

    public DeviceStatusService(KeyBoxRepository boxes, DeviceEventRecorder recorder, Clock clock,
                               CodeSyncService codeSync, SlotSnapshotReconciler snapshots,
                               ApplicationEventPublisher events) {
        this.codeSync = codeSync;
        this.boxes = boxes;
        this.recorder = recorder;
        this.clock = clock;
        this.snapshots = snapshots;
        this.events = events;
    }

    @Transactional
    public void handle(String deviceId, StatusMessage status) {
        boxes.findByDeviceId(deviceId).ifPresentOrElse(box -> {
            Instant now = clock.instant();
            if (Boolean.TRUE.equals(status.online())) {
                //a status without a time (box clock not known yet) counts as information of its arrival
                Instant reportedAt = status.at() == null ? now : status.at();
                boolean cameBack = box.heartbeat(now, status.firmware(), status.mode(), reportedAt);
                if (cameBack) {
                    recorder.record(box, null, EventType.DEVICE_ONLINE, now, "box is online");
                }
                //the sensors reported at connect correct what was missed while the box was away
                snapshots.reconcile(box, status.at(), status.slots());
                //a box that is alive gets the live code list until it confirms the current version
                codeSync.syncIfNeeded(box);
                //the time goes out after the commit, at connect and with every heartbeat
                events.publishEvent(new HeartbeatReceivedEvent(box.getDeviceId()));
            } else if (box.markOffline()) {
                recorder.record(box, null, EventType.DEVICE_OFFLINE, now, "last will received");
            }
        }, () -> log.warn("status from unknown device {}", deviceId));
    }
}
