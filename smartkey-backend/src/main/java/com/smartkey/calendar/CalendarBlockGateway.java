package com.smartkey.calendar;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface CalendarBlockGateway {
    boolean hasConflict(UUID cabinId, Instant from, Instant to);

    boolean hasConflictExcept(UUID cabinId, UUID reservationId, Instant from, Instant to);

    boolean hasConflictIgnoringIcalEvent(UUID cabinId, UUID icalEventId, Instant from, Instant to);

    List<UUID> findAvailablePublicCabinIds(String slug, Instant checkIn, Instant checkOut, int guests);

    List<AvailabilityPeriod> findUnavailablePeriods(UUID cabinId, Instant from, Instant to);
}
