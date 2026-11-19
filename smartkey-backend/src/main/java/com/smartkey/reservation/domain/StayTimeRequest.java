package com.smartkey.reservation.domain;

import java.time.Instant;
import java.util.UUID;

//one early check-in or late check-out request, requestedAt is the new check-in or check-out instant
public record StayTimeRequest(UUID id, UUID reservationId, StayTimeKind kind, Instant requestedAt,
                              Instant originalAt, String guestNote, StayTimeRequestStatus status,
                              String decisionReason, Instant createdAt, Instant decidedAt) {
}
