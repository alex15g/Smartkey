package com.smartkey.reservation.service;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.reservation.domain.ReservationStatus;

//small read model so other modules never see the entity
public record ReservationView(UUID id, UUID cabinId, ReservationStatus status, Instant checkIn, Instant checkOut) {
}
