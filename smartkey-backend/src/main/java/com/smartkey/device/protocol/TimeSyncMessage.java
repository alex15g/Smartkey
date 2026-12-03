package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.UUID;

//server to box: the current backend time, used by the box only while sntp has not answered
//it is not an outbox command: no expiresAt, no ack, sent with qos 0
public record TimeSyncMessage(UUID commandId, String type, long epochSeconds) {

    public static final String TYPE = "TIME";

    public static TimeSyncMessage of(UUID commandId, Instant now) {
        return new TimeSyncMessage(commandId, TYPE, now.getEpochSecond());
    }
}
