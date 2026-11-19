package com.smartkey.access.web;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.access.domain.AccessWindows;
import com.smartkey.access.service.AccessCodeState;
import com.smartkey.access.service.AccessCodeState.PhaseState;

public record AccessCodeStateResponse(
        UUID reservationId,
        boolean issued,
        boolean validPair,
        Instant issuedAt,
        PhaseState arrival,
        PhaseState departure,
        Instant arrivalFrom,
        Instant arrivalUntil,
        Instant departureFrom,
        Instant departureUntil) {

    public static AccessCodeStateResponse from(AccessCodeState state) {
        AccessWindows windows = state.windows();
        return new AccessCodeStateResponse(state.reservationId(), state.issued(), state.validPair(), state.issuedAt(),
                state.arrival(), state.departure(),
                windows == null ? null : windows.arrivalFrom(), windows == null ? null : windows.arrivalUntil(),
                windows == null ? null : windows.departureFrom(), windows == null ? null : windows.departureUntil());
    }
}
