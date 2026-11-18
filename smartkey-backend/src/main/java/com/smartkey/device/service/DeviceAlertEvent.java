package com.smartkey.device.service;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.device.domain.EventType;

//published for every event the owner must hear about, notifications listen to it
public record DeviceAlertEvent(UUID eventId, UUID keyBoxId, UUID ownerId, String deviceId, EventType type,
                               Integer slotNumber, Instant at) {
}
