package com.smartkey.device.service;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.device.domain.EventType;

//published for every event the owner must hear about, notifications listen to it
//detail is the fixed word kept with the event, for example OFFLINE for an opening while the box was offline
public record DeviceAlertEvent(UUID eventId, UUID keyBoxId, UUID ownerId, String deviceId, EventType type,
                               Integer slotNumber, Instant at, String detail) {

    public DeviceAlertEvent(UUID eventId, UUID keyBoxId, UUID ownerId, String deviceId, EventType type,
                            Integer slotNumber, Instant at) {
        this(eventId, keyBoxId, ownerId, deviceId, type, slotNumber, at, null);
    }
}
