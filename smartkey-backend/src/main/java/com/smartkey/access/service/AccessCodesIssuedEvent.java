package com.smartkey.access.service;

import java.util.UUID;

import com.smartkey.access.domain.AccessWindows;

public final class AccessCodesIssuedEvent {

    private final UUID reservationId;
    private final String arrivalCode;
    private final String departureCode;
    private final AccessWindows windows;

    public AccessCodesIssuedEvent(UUID reservationId, String arrivalCode, String departureCode,
                                  AccessWindows windows) {
        this.reservationId = reservationId;
        this.arrivalCode = arrivalCode;
        this.departureCode = departureCode;
        this.windows = windows;
    }

    public UUID reservationId() { return reservationId; }
    public String arrivalCode() { return arrivalCode; }
    public String departureCode() { return departureCode; }
    public AccessWindows windows() { return windows; }
}
