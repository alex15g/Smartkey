package com.smartkey.messaging.domain;

import java.time.Instant;
import java.time.LocalTime;
import java.util.List;

import com.smartkey.reservation.domain.StayTimeRequest;

public record GuestReservationView(String guestName, String status, String propertyName, String location,
        String cabinName,
        Instant checkIn, Instant checkOut, int guestCount, String paymentMethod, String paymentInstructions,
        String paymentStatus, String cancellationPolicyVersion, String cancellationPolicy,
        boolean cancellationAllowed, LocalTime standardCheckInTime, String timezone, String arrivalInstructions,
        boolean earlyCheckInRequestAllowed, boolean lateCheckOutRequestAllowed, List<StayTimeRequest> stayTimeRequests) {
}
