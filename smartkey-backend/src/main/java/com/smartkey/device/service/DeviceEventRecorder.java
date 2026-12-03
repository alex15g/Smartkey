package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.DeviceEventRepository;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.protocol.EventMessage;

//one place that stores an event and raises the alert when it needs one
@Component
public class DeviceEventRecorder {

    private final DeviceEventRepository events;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;

    public DeviceEventRecorder(DeviceEventRepository events, ApplicationEventPublisher publisher, Clock clock) {
        this.events = events;
        this.publisher = publisher;
        this.clock = clock;
    }

    public DeviceEvent record(KeyBox box, Integer slotNumber, EventType type, Instant occurredAt, String detail) {
        return record(box, slotNumber, type, occurredAt, detail, false, null);
    }

    //an event sent by the box keeps its delivery flags
    public DeviceEvent record(KeyBox box, Integer slotNumber, Instant occurredAt, EventMessage message) {
        return record(box, slotNumber, message.type(), occurredAt, message.detail(), message.deliveredLate(),
                message.previousMode());
    }

    private DeviceEvent record(KeyBox box, Integer slotNumber, EventType type, Instant occurredAt, String detail,
                               boolean late, String previousMode) {
        Instant now = clock.instant();
        Instant when = occurredAt == null ? now : occurredAt;
        DeviceEvent recorded = events.save(new DeviceEvent(box.getId(), slotNumber, type, when, now, detail, late,
                previousMode));
        if (type.isAlert()) {
            publisher.publishEvent(new DeviceAlertEvent(recorded.getId(), box.getId(), box.getOwnerId(), box.getDeviceId(),
                    type, slotNumber, when, recorded.getDetail()));
        } else if (type.isOwnerNotice()) {
            publisher.publishEvent(new DeviceNoticeEvent(recorded.getId(), box.getId(), box.getOwnerId(),
                    box.getDeviceId(), type, when));
        }
        return recorded;
    }

}
