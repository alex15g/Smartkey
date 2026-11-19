package com.smartkey.messaging.service;

import java.util.UUID;

import com.smartkey.messaging.domain.MessageType;

//published once when a guest message reaches the terminal failed state, never carries content or recipient
public record GuestMessageFailedEvent(UUID messageId, UUID ownerId, UUID reservationId, MessageType type,
                                      String errorCategory) {
}
