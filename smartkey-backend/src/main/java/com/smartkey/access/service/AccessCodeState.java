package com.smartkey.access.service;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.access.domain.AccessWindows;

//what is known about the active codes of a reservation, never the code values
public record AccessCodeState(UUID reservationId, boolean issued, boolean validPair, Instant issuedAt,
                              PhaseState arrival, PhaseState departure, AccessWindows windows) {

    //none: no code of this phase; active: not used and not expired (the window may open later)
    public enum PhaseState { NONE, ACTIVE, USED, EXPIRED }

    public static AccessCodeState notIssued(UUID reservationId) {
        return new AccessCodeState(reservationId, false, false, null, PhaseState.NONE, PhaseState.NONE, null);
    }
}
