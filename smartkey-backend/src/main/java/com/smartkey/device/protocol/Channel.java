package com.smartkey.device.protocol;

import java.util.Locale;
import java.util.Optional;

//the last segment of a device topic
public enum Channel {
    SCAN,
    COMMANDS,
    ACKS,
    EVENTS,
    STATUS;

    public String segment() {
        return name().toLowerCase(Locale.ROOT);
    }

    static Optional<Channel> fromSegment(String segment) {
        for (Channel channel : values()) {
            if (channel.segment().equals(segment)) {
                return Optional.of(channel);
            }
        }
        return Optional.empty();
    }
}
