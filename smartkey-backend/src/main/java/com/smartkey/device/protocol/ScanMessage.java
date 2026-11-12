package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

//box to server: someone typed a code at a slot
public record ScanMessage(UUID messageId, int slot, String code, Instant scannedAt) {

    public ScanMessage {
        Objects.requireNonNull(messageId, "messageId is required");
        Objects.requireNonNull(code, "code is required");
    }
}
