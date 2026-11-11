package com.smartkey.reservation.domain;

import java.time.Instant;

import com.smartkey.shared.error.BusinessRuleException;

// half open interval: check in included, check out excluded
public record StayPeriod(Instant checkIn, Instant checkOut) {

    public StayPeriod {
        if (checkIn == null || checkOut == null) {
            throw new BusinessRuleException("check in and check out are required");
        }
        if (!checkOut.isAfter(checkIn)) {
            throw new BusinessRuleException("check out must be after check in");
        }
    }

    public boolean overlaps(StayPeriod other) {
        return checkIn.isBefore(other.checkOut) && other.checkIn.isBefore(checkOut);
    }
}
