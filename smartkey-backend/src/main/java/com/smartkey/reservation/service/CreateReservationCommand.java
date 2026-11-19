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
        String paymentInstructionsSnapshot,
        String privacyNoticeVersion) {

    //without a privacy notice version no consent is recorded (owner and calendar bookings)
    public CreateReservationCommand(UUID cabinId, String guestName, String guestEmail, int guestCount,
                                    Instant checkIn, Instant checkOut, ReservationSource source,
                                    LocalTime estimatedArrivalTime, String guestNotes, Instant termsAcceptedAt,
                                    String termsVersion, String termsSnapshot, String cancellationVersion,
                                    String cancellationSnapshot, boolean guestCancellationEnabled,
                                    int cancellationDeadlineHours,
                                    com.smartkey.reservation.domain.OfflinePaymentMethod paymentMethod,
                                    String paymentInstructionsSnapshot) {
        this(cabinId, guestName, guestEmail, guestCount, checkIn, checkOut, source, estimatedArrivalTime,
                guestNotes, termsAcceptedAt, termsVersion, termsSnapshot, cancellationVersion,
                cancellationSnapshot, guestCancellationEnabled, cancellationDeadlineHours, paymentMethod,
                paymentInstructionsSnapshot, null);
    }

    public CreateReservationCommand(UUID cabinId, String guestName, String guestEmail, int guestCount,
                                    Instant checkIn, Instant checkOut, ReservationSource source) {
        this(cabinId, guestName, guestEmail, guestCount, checkIn, checkOut, source, null, null, null,
                null, null, null, null, false, 24, null, null);
    }
}
