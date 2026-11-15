package com.smartkey.messaging.domain;

import java.time.Instant;
import java.util.UUID;

public record GuestMessageRecord(UUID id, UUID reservationId, UUID ownerId, MessageType type, String recipientEmail,
                                 int revision, MessageStatus status, Instant scheduledAt, Instant nextAttemptAt,
                                 int attempts, Instant processingStartedAt, Instant sentAt, String lastError,
                                 boolean codesPrepared, String encryptionKeyId, byte[] nonce, byte[] encryptedPayload,
                                 Instant payloadExpiresAt, Instant createdAt) {
}
