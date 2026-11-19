package com.smartkey.reservation.service;

import java.util.UUID;

//a public booking was confirmed on creation because the cabin accepts instant bookings
public record InstantBookingConfirmedEvent(UUID reservationId) {
}
