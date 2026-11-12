package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

//box to server: the answer to one command
public record AckMessage(UUID messageId, UUID commandId, AckStatus status, String reason, Instant at) {

    public AckMessage {
        Objects.requireNonNull(messageId, "messageId is required");
        Objects.requireNonNull(commandId, "commandId is required");
        Objects.requireNonNull(status, "status is required");
    }
}
