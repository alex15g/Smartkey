package com.smartkey.ical;

import java.time.LocalDate;
import java.util.UUID;

//published inside the sync transaction, the owner module turns it into a notification
public record IcalEventAlert(UUID ownerId, UUID eventId, Type type, String cabinName,
                             LocalDate startDate, LocalDate endDate) {

    public enum Type {
        CONFLICT,
        DATES_CHANGED,
        REMOVED
    }
}
