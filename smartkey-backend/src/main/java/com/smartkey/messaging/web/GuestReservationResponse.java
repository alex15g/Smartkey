package com.smartkey.messaging.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;

import com.smartkey.messaging.domain.GuestReservationView;
import com.smartkey.owner.HouseGuideService;
import com.smartkey.reservation.service.GuestCheckInService;

public record GuestReservationResponse(String guestName, String status, String propertyName, String location,
        String cabinName,
        Instant checkIn, Instant checkOut, int guestCount, String paymentMethod, String paymentInstructions,
        String paymentStatus, String cancellationPolicyVersion, String cancellationPolicy,
        boolean cancellationAllowed, LocalTime standardCheckInTime, String timezone, String arrivalInstructions,
        boolean earlyCheckInRequestAllowed, boolean lateCheckOutRequestAllowed,
        List<GuestStayTimeRequestResponse> stayTimeRequests,
        String houseRules, List<HouseGuideService.GuestSection> houseGuide, boolean checkInAllowed,
        GuestCheckInService.GuestCheckIn onlineCheckIn, BigDecimal totalPrice, BigDecimal amountPaid,
        BigDecimal amountDue, String priceCurrency) {
    public static GuestReservationResponse from(GuestReservationView view) {
        return new GuestReservationResponse(view.guestName(), view.status(), view.propertyName(), view.location(),
                view.cabinName(),
                view.checkIn(), view.checkOut(), view.guestCount(), view.paymentMethod(), view.paymentInstructions(),
                view.paymentStatus(), view.cancellationPolicyVersion(), view.cancellationPolicy(),
                view.cancellationAllowed(), view.standardCheckInTime(), view.timezone(), view.arrivalInstructions(),
                view.earlyCheckInRequestAllowed(), view.lateCheckOutRequestAllowed(),
                view.stayTimeRequests().stream().map(GuestStayTimeRequestResponse::from).toList(),
                view.houseRules(), view.houseGuide(), view.checkInAllowed(), view.onlineCheckIn(), view.totalPrice(), view.amountPaid(),
                view.amountDue(), view.priceCurrency());
    }
}
