package com.smartkey.reservation.service;

import java.util.UUID;

public record ReservationUpdatedEvent(UUID reservationId, int revision) {
}
