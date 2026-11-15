package com.smartkey.messaging.domain;

import java.time.Instant;

public record GuestReservationView(String guestName, String cabinName, Instant checkIn, Instant checkOut,
                                   int guestCount) {
}
