package com.smartkey.messaging.domain;

import java.time.Instant;
import java.util.UUID;

public record MessageTemplateRecord(UUID id, UUID ownerId, MessageType type, String subjectTemplate,
                                    String bodyTemplate, boolean enabled, Instant createdAt, Instant updatedAt) {
}
