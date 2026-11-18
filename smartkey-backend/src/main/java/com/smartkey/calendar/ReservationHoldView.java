package com.smartkey.calendar;

import java.time.Instant;
import java.util.UUID;

public record ReservationHoldView(UUID id, UUID cabinId, Instant startAt, Instant endAt,
                                  Instant expiresAt, String reason) {
}
