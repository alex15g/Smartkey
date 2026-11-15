package com.smartkey.access.service;

import java.util.UUID;

public final class AccessCodesIssuedEvent {

    private final UUID reservationId;
    private final String arrivalCode;
    private final String departureCode;

    public AccessCodesIssuedEvent(UUID reservationId, String arrivalCode, String departureCode) {
        this.reservationId = reservationId;
        this.arrivalCode = arrivalCode;
        this.departureCode = departureCode;
    }

    public UUID reservationId() { return reservationId; }
    public String arrivalCode() { return arrivalCode; }
    public String departureCode() { return departureCode; }
}
