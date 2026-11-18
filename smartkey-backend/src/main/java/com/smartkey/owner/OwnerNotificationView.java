package com.smartkey.owner;

import java.time.Instant;
import java.util.UUID;

public record OwnerNotificationView(UUID id, String category, String title, String body,
                                    String entityType, UUID entityId, Instant createdAt,
                                    Instant readAt, String emailStatus) {
}
