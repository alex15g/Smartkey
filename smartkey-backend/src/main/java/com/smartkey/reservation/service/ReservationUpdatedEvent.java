package com.smartkey.reservation.service;

import java.util.UUID;

//stayChanged is true when dates, guest count or total price changed
public record ReservationUpdatedEvent(UUID reservationId, int revision, boolean stayChanged) {
}
