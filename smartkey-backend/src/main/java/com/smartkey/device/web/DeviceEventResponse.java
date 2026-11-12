package com.smartkey.device.web;

import java.time.Instant;

import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.EventType;

public record DeviceEventResponse(EventType type, Integer slotNumber, Instant occurredAt, String detail) {

    public static DeviceEventResponse from(DeviceEvent event) {
        return new DeviceEventResponse(event.getType(), event.getSlotNumber(), event.getOccurredAt(), event.getDetail());
    }
}
