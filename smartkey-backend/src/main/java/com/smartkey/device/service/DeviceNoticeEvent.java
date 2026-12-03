package com.smartkey.device.service;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.device.domain.EventType;

//published for an event the owner sees in the portal only, it is not an alert
public record DeviceNoticeEvent(UUID eventId, UUID keyBoxId, UUID ownerId, String deviceId, EventType type,
                                Instant at) {
}
