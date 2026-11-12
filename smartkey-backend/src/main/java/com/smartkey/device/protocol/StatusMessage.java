package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.Objects;

import com.smartkey.device.domain.KeyBoxMode;

//box to server, retained: heartbeat, the last will of the box is {"online":false}
public record StatusMessage(Boolean online, String firmware, KeyBoxMode mode, Instant at) {
    public StatusMessage {
        Objects.requireNonNull(online, "online is required");
    }
}
