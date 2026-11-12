package com.smartkey.device.domain;

//sync codes and capture are reserved for degraded mode and the camera
public enum CommandType {
    UNLOCK,
    DENY,
    SYNC_CODES,
    CAPTURE
}
