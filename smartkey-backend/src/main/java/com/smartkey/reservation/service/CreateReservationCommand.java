package com.smartkey.reservation.service;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.reservation.domain.ReservationSource;

public record CreateReservationCommand(
        UUID cabinId,
        String guestName,
        String guestEmail,
        int guestCount,
        Instant checkIn,
        Instant checkOut,
        ReservationSource source) {
}
