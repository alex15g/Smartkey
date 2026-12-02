package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.smartkey.device.domain.EventType;

//box to server: something happened, slot is empty for events of the whole box
//codeRef, outcome and syncVersion are used only by OFFLINE_CODE_USED, the report never carries the pin
//late and previousMode are optional, an older firmware leaves them out
public record EventMessage(UUID messageId, EventType type, Integer slot, Instant occurredAt, String detail,
                           UUID codeRef, String outcome, Long syncVersion, Boolean late, String previousMode) {

    public EventMessage {
        Objects.requireNonNull(messageId, "messageId is required");
        Objects.requireNonNull(type, "type is required");
    }

    public EventMessage(UUID messageId, EventType type, Integer slot, Instant occurredAt, String detail) {
        this(messageId, type, slot, occurredAt, detail, null, null, null, null, null);
    }

    public boolean deliveredLate() {
        return Boolean.TRUE.equals(late);
    }
}
