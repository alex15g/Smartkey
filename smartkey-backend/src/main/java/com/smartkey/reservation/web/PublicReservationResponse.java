package com.smartkey.reservation.web;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import com.smartkey.reservation.service.PublicBookingResult;

public record PublicReservationResponse(@JsonUnwrapped ReservationResponse reservation, String guestReservationUrl) {

    public static PublicReservationResponse from(PublicBookingResult result) {
        return new PublicReservationResponse(ReservationResponse.from(result.reservation()),
                result.guestReservationUrl());
    }
}
