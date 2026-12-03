package com.smartkey.reservation.service;

import java.time.Instant;
import java.util.UUID;

//checkedOutAt is when the stay really ended (key back and door closed), not the planned check-out
public record ReservationCheckedOutEvent(UUID reservationId, Instant checkedOutAt) {
}
