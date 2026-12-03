package com.smartkey.reservation.service;

import com.smartkey.reservation.domain.Reservation;

public record ReservationExtension(Reservation reservation, boolean priceRecalculated) {
}
