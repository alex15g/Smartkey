package com.smartkey.reservation.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationSource;
import com.smartkey.reservation.domain.ReservationStatus;

public record ReservationResponse(
        UUID id,
        UUID cabinId,
        String guestName,
        String guestEmail,
        int guestCount,
        Instant checkIn,
        Instant checkOut,
        ReservationStatus status,
        ReservationSource source,
        BigDecimal totalPrice,
        String currency,
        String paymentStatus,
        String paymentMethod,
        String decisionReason,
        String ownerNote,
        BigDecimal depositAmount,
        Instant depositDueAt,
        Instant balanceDueAt,
        boolean depositOverdue,
        boolean balanceOverdue,
        boolean paymentOverdue,
        boolean priceManuallySet,
        BigDecimal cancellationPenaltyAmount,
        String cancellationPenaltyNote,
        boolean anonymized,
        String couponCode,
        BigDecimal couponDiscount) {

    //a freshly created reservation has no payment terms yet, so nothing can be overdue
    public static ReservationResponse from(Reservation reservation) {
        return from(reservation, Instant.MIN);
    }

    public static ReservationResponse from(Reservation reservation, Instant now) {
        boolean depositOverdue = reservation.isDepositOverdue(now);
        boolean balanceOverdue = reservation.isBalanceOverdue(now);
        return new ReservationResponse(reservation.getId(), reservation.getCabinId(),
                reservation.getGuestName(), reservation.getGuestEmail(), reservation.getGuestCount(),
                reservation.getCheckInAt(), reservation.getCheckOutAt(),
                reservation.getStatus(), reservation.getSource(),
                reservation.getTotalPrice(), reservation.getPriceCurrency(), reservation.getPublicPaymentStatus(),
                reservation.getPaymentMethod() == null ? null : reservation.getPaymentMethod().name(),
                reservation.getDecisionReason(), reservation.getOwnerNote(),
                reservation.getDepositAmount(), reservation.getDepositDueAt(), reservation.getBalanceDueAt(),
                depositOverdue, balanceOverdue, depositOverdue || balanceOverdue,
                reservation.isPriceManuallySet(),
                reservation.getCancellationPenaltyAmount(), reservation.getCancellationPenaltyNote(),
                reservation.isAnonymized(), reservation.getCouponCode(), reservation.getCouponDiscount());
    }
}
