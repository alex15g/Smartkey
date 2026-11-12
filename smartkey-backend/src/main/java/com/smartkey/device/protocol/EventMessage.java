package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.smartkey.device.domain.EventType;

//box to server: something happened, slot is empty for events of the whole box
public record EventMessage(UUID messageId, EventType type, Integer slot, Instant occurredAt, String detail) {

    public EventMessage {
        Objects.requireNonNull(messageId, "messageId is required");
        Objects.requireNonNull(type, "type is required");
    }
}
