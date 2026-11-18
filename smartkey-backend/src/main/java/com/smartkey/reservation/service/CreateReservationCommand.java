package com.smartkey.reservation.service;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

import com.smartkey.reservation.domain.ReservationSource;

public record CreateReservationCommand(
        UUID cabinId,
        String guestName,
        String guestEmail,
        int guestCount,
        Instant checkIn,
        Instant checkOut,
        ReservationSource source,
        LocalTime estimatedArrivalTime,
        String guestNotes,
        Instant termsAcceptedAt,
        String termsVersion,
        String termsSnapshot,
        String cancellationVersion,
        String cancellationSnapshot,
        boolean guestCancellationEnabled,
        int cancellationDeadlineHours,
        com.smartkey.reservation.domain.OfflinePaymentMethod paymentMethod,
        String paymentInstructionsSnapshot) {

    public CreateReservationCommand(UUID cabinId, String guestName, String guestEmail, int guestCount,
                                    Instant checkIn, Instant checkOut, ReservationSource source) {
        this(cabinId, guestName, guestEmail, guestCount, checkIn, checkOut, source, null, null, null,
                null, null, null, null, false, 24, null, null);
    }
}
