package com.smartkey.reservation.service;

import java.util.UUID;

import com.smartkey.reservation.domain.StayTimeKind;

//published when a guest sends an early check-in or late check-out request
public record StayTimeRequestedEvent(UUID reservationId, UUID requestId, StayTimeKind kind) {
}
