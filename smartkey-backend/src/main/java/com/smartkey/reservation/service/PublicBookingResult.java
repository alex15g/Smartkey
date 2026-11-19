package com.smartkey.reservation.service;

import com.smartkey.reservation.domain.Reservation;

public record PublicBookingResult(Reservation reservation, String guestReservationUrl) {
}
