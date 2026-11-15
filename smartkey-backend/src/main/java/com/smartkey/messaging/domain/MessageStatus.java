package com.smartkey.messaging.domain;

public enum MessageStatus {
    SCHEDULED,
    PENDING,
    PROCESSING,
    SENT,
    RETRYING,
    FAILED,
    CANCELLED
}
