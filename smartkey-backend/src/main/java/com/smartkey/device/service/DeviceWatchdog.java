package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxRepository;

//a box that lost power or wifi has no time to send a last will, silence is the signal
@Service
public class DeviceWatchdog {

    private final KeyBoxRepository boxes;
    private final DeviceEventRecorder recorder;
    private final DeviceProperties properties;
    private final Clock clock;

    public DeviceWatchdog(KeyBoxRepository boxes, DeviceEventRecorder recorder,
                          DeviceProperties properties, Clock clock) {
        this.boxes = boxes;
        this.recorder = recorder;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public int markSilentOffline() {
        Instant now = clock.instant();
        List<KeyBox> silent = boxes.findOnlineSilentSince(now.minus(properties.heartbeatTimeout()));
        for (KeyBox box : silent) {
            box.markOffline();
            recorder.record(box, null, EventType.DEVICE_OFFLINE, now, "no heartbeat since " + box.getLastSeenAt());
        }
        return silent.size();
    }
}
