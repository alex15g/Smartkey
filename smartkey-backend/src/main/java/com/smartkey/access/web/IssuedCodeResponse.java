package com.smartkey.access.web;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.access.domain.AccessWindows;
import com.smartkey.access.service.IssuedCode;

public record IssuedCodeResponse(
        UUID reservationId,
        String arrivalCode,
        String departureCode,
        Instant arrivalFrom,
        Instant arrivalUntil,
        Instant departureFrom,
        Instant departureUntil) {

    public static IssuedCodeResponse from(IssuedCode issued) {
        AccessWindows windows = issued.windows();
        return new IssuedCodeResponse(issued.reservationId(), issued.arrivalCode(), issued.departureCode(), windows.arrivalFrom(),
                windows.arrivalUntil(), windows.departureFrom(), windows.departureUntil());
    }
}
