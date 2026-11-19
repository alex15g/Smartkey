package com.smartkey.reservation.service;

import java.util.UUID;

//published only when the guest cancels through the guest page, owner cancellations do not use it
public record GuestCancelledReservationEvent(UUID reservationId) {
}
