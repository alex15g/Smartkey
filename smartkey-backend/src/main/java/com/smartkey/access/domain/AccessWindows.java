package com.smartkey.access.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import com.smartkey.shared.error.BusinessRuleException;

//arrival and departure windows of one code, the end of a window is not included
public record AccessWindows(Instant arrivalFrom, Instant arrivalUntil, Instant departureFrom, Instant departureUntil) {

    public AccessWindows {
        boolean valid = arrivalUntil.isAfter(arrivalFrom)
                && departureUntil.isAfter(departureFrom)
                && !departureFrom.isBefore(arrivalUntil);
        if (!valid) {
            throw new BusinessRuleException("invalid access windows");
        }
    }

    //arrival runs until the departure window opens, so the two never overlap
    //the lead is cut for very short stays
    public static AccessWindows forStay(Instant checkIn, Instant checkOut, Duration departureLead,
                                        Duration departureGrace) {
        Duration half = Duration.between(checkIn, checkOut).dividedBy(2);
        Duration lead = departureLead.compareTo(half) < 0 ? departureLead : half;
        Instant departureFrom = checkOut.minus(lead);
        return new AccessWindows(checkIn, departureFrom, departureFrom, checkOut.plus(departureGrace));
    }

    public Optional<AccessPhase> phaseAt(Instant now, boolean arrivalUsed, boolean departureUsed) {
        if (!arrivalUsed && inside(now, arrivalFrom, arrivalUntil)) {
            return Optional.of(AccessPhase.ARRIVAL);
        }
        if (!departureUsed && inside(now, departureFrom, departureUntil)) {
            return Optional.of(AccessPhase.DEPARTURE);
        }
        return Optional.empty();
    }

    private boolean inside(Instant now, Instant from, Instant until) {
        return !now.isBefore(from) && now.isBefore(until);
    }
}
