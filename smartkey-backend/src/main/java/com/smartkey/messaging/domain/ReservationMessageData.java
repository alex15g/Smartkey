package com.smartkey.messaging.domain;

import java.time.Instant;
import java.util.UUID;

public record ReservationMessageData(UUID reservationId, UUID cabinId, UUID ownerId, String guestName,
                                     String guestEmail, int guestCount, String cabinName,
                                     Instant checkIn, Instant checkOut, String status) {
}
