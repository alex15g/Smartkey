package com.smartkey.reservation.service;

import java.util.UUID;

//the stay window passed without a check-in
public record ReservationNoShowEvent(UUID reservationId, UUID cabinId) {
}
