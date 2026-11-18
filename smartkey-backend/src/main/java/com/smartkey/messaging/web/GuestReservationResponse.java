package com.smartkey.messaging.web;

import java.time.Instant;
import java.time.LocalTime;

import com.smartkey.messaging.domain.GuestReservationView;

public record GuestReservationResponse(String guestName, String status, String propertyName, String location,
        String cabinName,
        Instant checkIn, Instant checkOut, int guestCount, String paymentMethod, String paymentInstructions,
        String paymentStatus, String cancellationPolicyVersion, String cancellationPolicy,
        boolean cancellationAllowed, LocalTime standardCheckInTime, String timezone, String arrivalInstructions) {
    public static GuestReservationResponse from(GuestReservationView view) {
        return new GuestReservationResponse(view.guestName(), view.status(), view.propertyName(), view.location(),
                view.cabinName(),
                view.checkIn(), view.checkOut(), view.guestCount(), view.paymentMethod(), view.paymentInstructions(),
                view.paymentStatus(), view.cancellationPolicyVersion(), view.cancellationPolicy(),
                view.cancellationAllowed(), view.standardCheckInTime(), view.timezone(), view.arrivalInstructions());
    }
}
