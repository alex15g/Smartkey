package com.smartkey.reservation.service;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.reservation.domain.StayTimeKind;

//published when the owner decides; checkIn and checkOut are the stored times after the decision
public record StayTimeDecidedEvent(UUID reservationId, StayTimeKind kind, boolean approved, Instant requestedAt,
                                   Instant checkIn, Instant checkOut) {
}
