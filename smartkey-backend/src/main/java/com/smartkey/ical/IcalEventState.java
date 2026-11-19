package com.smartkey.ical;

import java.time.Instant;
import java.util.UUID;

//what the owner sees for an imported event, derived from the stored columns
public enum IcalEventState {
    IMPORTED,
    CONFLICT,
    LINKED,
    DATES_CHANGED,
    REMOVED;

    static IcalEventState of(boolean conflicted, UUID linkedReservationId, Instant startAt, Instant endAt,
                             Instant linkedStartAt, Instant linkedEndAt, Instant removedAt) {
        if (removedAt != null) return REMOVED;
        boolean linked = linkedReservationId != null;
        if (linked && (!startAt.equals(linkedStartAt) || !endAt.equals(linkedEndAt))) return DATES_CHANGED;
        if (conflicted) return CONFLICT;
        return linked ? LINKED : IMPORTED;
    }
}
