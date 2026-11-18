package com.smartkey.calendar;

import java.time.Instant;
import java.util.UUID;

public record CalendarBlockView(UUID id, UUID cabinId, Instant startAt, Instant endAt, String reason) {
}
