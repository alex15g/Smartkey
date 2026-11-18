package com.smartkey.ical;

import java.time.Instant;
import java.util.UUID;

public record IcalImportFeedView(UUID id, UUID cabinId, boolean enabled, Instant lastSyncedAt,
                                 String lastErrorCategory) {
}
