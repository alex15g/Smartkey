package com.smartkey.device.web;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.EventType;

//late: the box sent the event after a reconnect, previousMode: only for MODE_CHANGED, null when unknown
public record DeviceEventResponse(UUID eventId, EventType type, Integer slotNumber, Instant occurredAt, String detail,
                                  boolean late, String previousMode) {

    public static DeviceEventResponse from(DeviceEvent event) {
        return new DeviceEventResponse(event.getId(), event.getType(), event.getSlotNumber(),
                event.getOccurredAt(), event.getDetail(), event.isLate(), event.getPreviousMode());
    }
}
