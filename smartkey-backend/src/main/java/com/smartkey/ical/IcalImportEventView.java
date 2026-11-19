package com.smartkey.ical;

import java.time.Instant;
import java.util.UUID;

public record IcalImportEventView(UUID id, UUID cabinId, Instant startAt, Instant endAt,
                                  String summary, boolean conflicted, IcalEventState state,
                                  UUID linkedReservationId, String linkedGuestName, Instant removedAt) {
}
