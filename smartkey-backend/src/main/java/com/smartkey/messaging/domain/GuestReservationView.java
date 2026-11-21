package com.smartkey.messaging.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;

import com.smartkey.owner.HouseGuideService;
import com.smartkey.reservation.domain.StayTimeRequest;
import com.smartkey.reservation.service.GuestCheckInService;

public record GuestReservationView(String guestName, String status, String propertyName, String location,
        String cabinName,
        Instant checkIn, Instant checkOut, int guestCount, String paymentMethod, String paymentInstructions,
        String paymentStatus, String cancellationPolicyVersion, String cancellationPolicy,
        boolean cancellationAllowed, LocalTime standardCheckInTime, String timezone, String arrivalInstructions,
        boolean earlyCheckInRequestAllowed, boolean lateCheckOutRequestAllowed, List<StayTimeRequest> stayTimeRequests,
        String houseRules, List<HouseGuideService.GuestSection> houseGuide, boolean checkInAllowed,
        GuestCheckInService.GuestCheckIn onlineCheckIn, BigDecimal totalPrice, BigDecimal amountPaid,
        BigDecimal amountDue, String priceCurrency) {
}
