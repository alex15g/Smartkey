package com.smartkey.reservation.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum ReservationStatus {
    PENDING,
    CONFIRMED,
    CHECKED_IN,
    CHECKED_OUT,
    CANCELLED,
    REJECTED,
    OVERDUE,
    NO_SHOW;

    private static final Map<ReservationStatus, Set<ReservationStatus>> ALLOWED =
            new EnumMap<>(ReservationStatus.class);

    static {
        ALLOWED.put(PENDING, EnumSet.of(CONFIRMED, CANCELLED, REJECTED));
        ALLOWED.put(CONFIRMED, EnumSet.of(CHECKED_IN, CANCELLED, NO_SHOW));
        ALLOWED.put(CHECKED_IN, EnumSet.of(CHECKED_OUT, OVERDUE));
        ALLOWED.put(OVERDUE, EnumSet.of(CHECKED_OUT));
        ALLOWED.put(CHECKED_OUT, EnumSet.noneOf(ReservationStatus.class));
        ALLOWED.put(CANCELLED, EnumSet.noneOf(ReservationStatus.class));
        ALLOWED.put(REJECTED, EnumSet.noneOf(ReservationStatus.class));
        ALLOWED.put(NO_SHOW, EnumSet.noneOf(ReservationStatus.class));
    }

    public boolean canMoveTo(ReservationStatus next) {
        return ALLOWED.get(this).contains(next);
    }

    // statuses that keep the dates taken
    public boolean blocksDates() {
        return this != CHECKED_OUT && this != CANCELLED && this != REJECTED && this != NO_SHOW;
    }

    public static Set<ReservationStatus> blocking() {
        Set<ReservationStatus> result = EnumSet.noneOf(ReservationStatus.class);
        for (ReservationStatus status : values()) {
            if (status.blocksDates()) {
                result.add(status);
            }
        }
        return result;
    }
}
