package com.smartkey.access.domain;

import java.time.Duration;
import java.time.Instant;

import com.smartkey.shared.error.BusinessRuleException;

//arrival and departure windows of one code, the end of a window is not included
public record AccessWindows(Instant arrivalFrom, Instant arrivalUntil, Instant departureFrom, Instant departureUntil) {

    public AccessWindows {
        boolean valid = arrivalUntil.isAfter(arrivalFrom)
                && departureUntil.isAfter(departureFrom)
                && !departureFrom.isBefore(arrivalFrom);
        if (!valid) {
            throw new BusinessRuleException("invalid access windows");
        }
    }

    //arrival keeps its configured cutoff; departure also needs a checked-in reservation
    //the lead is cut for very short stays
    public static AccessWindows forStay(Instant checkIn, Instant checkOut, Duration departureLead,
                                        Duration departureGrace) {
        Duration half = Duration.between(checkIn, checkOut).dividedBy(2);
        Duration lead = departureLead.compareTo(half) < 0 ? departureLead : half;
        Instant arrivalUntil = checkOut.minus(lead);
        return new AccessWindows(checkIn, arrivalUntil, checkIn, checkOut.plus(departureGrace));
    }

}
