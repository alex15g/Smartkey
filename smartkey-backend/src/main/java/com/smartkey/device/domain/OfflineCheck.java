package com.smartkey.device.domain;

//state of a door opening that happened while the box was in degraded mode
//pending: no backup code report justifies it yet, matched: one report does, alerted: the owner was told
public enum OfflineCheck {
    PENDING,
    MATCHED,
    ALERTED
}
