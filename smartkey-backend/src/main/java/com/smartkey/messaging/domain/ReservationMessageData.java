package com.smartkey.messaging.domain;

import java.time.Instant;
import java.util.UUID;

//timezone is the time zone of the property, guest emails and the access code email time follow it
public record ReservationMessageData(UUID reservationId, UUID cabinId, UUID ownerId, String guestName,
                                     String guestEmail, int guestCount, String cabinName,
                                     Instant checkIn, Instant checkOut, String status, String timezone) {
}
