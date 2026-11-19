package com.smartkey.reservation.service;

import java.util.UUID;

//published when the owner changes the total price of a reservation
public record ReservationPriceChangedEvent(UUID reservationId) {
}
