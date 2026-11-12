package com.smartkey.reservation.service;

import java.util.UUID;

public record ReservationOverdueEvent(UUID reservationId, UUID cabinId) {
}
