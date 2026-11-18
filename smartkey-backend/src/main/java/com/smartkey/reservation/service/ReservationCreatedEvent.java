package com.smartkey.reservation.service;

import java.util.UUID;

import com.smartkey.reservation.domain.ReservationStatus;

public record ReservationCreatedEvent(UUID reservationId, UUID cabinId, ReservationStatus status) {
}
