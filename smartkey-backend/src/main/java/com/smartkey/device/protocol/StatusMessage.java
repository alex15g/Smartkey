package com.smartkey.device.protocol;

import java.time.Instant;

import com.smartkey.device.domain.KeyBoxMode;

//box to server, retained: heartbeat, the last will of the box is {"online":false}
public record StatusMessage(boolean online, String firmware, KeyBoxMode mode, Instant at) {
}
