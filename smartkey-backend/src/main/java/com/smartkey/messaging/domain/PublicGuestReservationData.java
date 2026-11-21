package com.smartkey.messaging.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

public record PublicGuestReservationData(UUID reservationId, String reservationStatus, String guestName,
        String propertyName, String location, String cabinName, Instant checkIn, Instant checkOut, int guestCount,
        String paymentMethod, String paymentInstructions, String paymentStatus, String cancellationPolicyVersion,
        String cancellationPolicy, Boolean guestCancellationEnabled, Integer cancellationDeadlineHours,
        LocalTime standardCheckInTime, String timezone, String houseRules, BigDecimal totalPrice, BigDecimal paidAmount,
        String priceCurrency) { }
