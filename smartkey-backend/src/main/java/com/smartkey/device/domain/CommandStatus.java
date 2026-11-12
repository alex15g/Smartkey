package com.smartkey.device.domain;

import java.util.EnumSet;
import java.util.Set;

public enum CommandStatus {
    PENDING,
    SENT,
    ACKED,
    REJECTED,
    EXPIRED,
    FAILED;

    public static Set<CommandStatus> terminal() {
        return EnumSet.of(ACKED, REJECTED, EXPIRED, FAILED);
    }
}
