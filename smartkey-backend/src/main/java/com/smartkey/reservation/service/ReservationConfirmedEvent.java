package com.smartkey.reservation.service;

import java.util.UUID;

public record ReservationConfirmedEvent(UUID reservationId) {
}
