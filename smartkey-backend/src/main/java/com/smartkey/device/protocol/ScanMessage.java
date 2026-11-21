package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

//box to server: someone typed a code at a slot or tapped a staff card
//a missing type means CODE, so a firmware that does not know about cards keeps working
public record ScanMessage(UUID messageId, ScanType type, int slot, String code, String uid, Instant scannedAt) {

    public ScanMessage {
        Objects.requireNonNull(messageId, "messageId is required");
        type = type == null ? ScanType.CODE : type;
        if (type == ScanType.CODE) {
            Objects.requireNonNull(code, "code is required");
        } else if (uid == null || uid.isBlank()) {
            throw new IllegalArgumentException("uid is required for a card scan");
        }
    }

    //the scan of a code, the form used before cards existed
    public ScanMessage(UUID messageId, int slot, String code, Instant scannedAt) {
        this(messageId, ScanType.CODE, slot, code, null, scannedAt);
    }

    public boolean isCard() {
        return type == ScanType.RFID;
    }

    //a code and a card uid are secrets, they must not reach a log through the record text
    @Override
    public String toString() {
        return "ScanMessage[messageId=" + messageId + ", type=" + type + ", slot=" + slot + "]";
    }
}
