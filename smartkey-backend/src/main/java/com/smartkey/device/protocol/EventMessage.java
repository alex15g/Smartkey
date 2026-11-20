package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.smartkey.device.domain.EventType;

//box to server: something happened, slot is empty for events of the whole box
//codeRef, outcome and syncVersion are used only by OFFLINE_CODE_USED, the report never carries the pin
public record EventMessage(UUID messageId, EventType type, Integer slot, Instant occurredAt, String detail,
                           UUID codeRef, String outcome, Long syncVersion) {

    public EventMessage {
        Objects.requireNonNull(messageId, "messageId is required");
        Objects.requireNonNull(type, "type is required");
    }

    public EventMessage(UUID messageId, EventType type, Integer slot, Instant occurredAt, String detail) {
        this(messageId, type, slot, occurredAt, detail, null, null, null);
    }
}
