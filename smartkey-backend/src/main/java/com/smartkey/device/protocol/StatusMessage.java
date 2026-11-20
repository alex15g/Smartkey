package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import com.smartkey.device.domain.KeyBoxMode;

//box to server, retained: heartbeat, the last will of the box is {"online":false}
//slots is only sent at connect, an older firmware leaves it out
public record StatusMessage(Boolean online, String firmware, KeyBoxMode mode, Instant at, List<SlotSnapshot> slots) {
    public StatusMessage {
        Objects.requireNonNull(online, "online is required");
    }

    public StatusMessage(Boolean online, String firmware, KeyBoxMode mode, Instant at) {
        this(online, firmware, mode, at, null);
    }
}
