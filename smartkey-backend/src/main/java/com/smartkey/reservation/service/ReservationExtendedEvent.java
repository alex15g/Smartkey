package com.smartkey.reservation.service;

import java.time.Instant;
import java.util.UUID;

//a checked in stay got a later check-out, the pins stay the same and only their windows move
public record ReservationExtendedEvent(UUID reservationId, UUID cabinId, Instant checkIn, Instant checkOut) {
}
