package com.smartkey.reservation.service;

import java.util.UUID;

//published by the reservation module, other modules react without the reservation module knowing them
public record ReservationCancelledEvent(UUID reservationId, UUID cabinId) {
}
