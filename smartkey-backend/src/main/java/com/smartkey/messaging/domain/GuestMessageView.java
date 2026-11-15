package com.smartkey.messaging.domain;

import java.time.Instant;
import java.util.UUID;

public record GuestMessageView(UUID id, UUID reservationId, MessageType type, String recipientEmail,
                               MessageStatus status, Instant scheduledAt, Instant sentAt,
                               int attempts, String lastError, Instant createdAt) {
}
