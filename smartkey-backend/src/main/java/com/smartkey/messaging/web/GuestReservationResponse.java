package com.smartkey.messaging.web;

import java.time.Instant;

import com.smartkey.messaging.domain.GuestReservationView;

public record GuestReservationResponse(String guestName, String cabinName, Instant checkIn, Instant checkOut,
                                      int guestCount) {
    public static GuestReservationResponse from(GuestReservationView view) {
        return new GuestReservationResponse(view.guestName(), view.cabinName(), view.checkIn(), view.checkOut(),
                view.guestCount());
    }
}
