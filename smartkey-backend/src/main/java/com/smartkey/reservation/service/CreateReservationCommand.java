package com.smartkey.reservation.service;

import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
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
        String privacyNoticeVersion,
        List<UUID> extraIds,
        String couponCode) {

    //missing extras mean none, owner and calendar bookings never use extras or coupons
    public CreateReservationCommand {
        extraIds = extraIds == null ? List.of() : List.copyOf(extraIds);
    }

    //a booking without extras and without a coupon
    public CreateReservationCommand(UUID cabinId, String guestName, String guestEmail, int guestCount,
                                    Instant checkIn, Instant checkOut, ReservationSource source,
                                    LocalTime estimatedArrivalTime, String guestNotes, Instant termsAcceptedAt,
                                    String termsVersion, String termsSnapshot, String cancellationVersion,
                                    String cancellationSnapshot, boolean guestCancellationEnabled,
                                    int cancellationDeadlineHours,
                                    com.smartkey.reservation.domain.OfflinePaymentMethod paymentMethod,
                                    String paymentInstructionsSnapshot, String privacyNoticeVersion) {
        this(cabinId, guestName, guestEmail, guestCount, checkIn, checkOut, source, estimatedArrivalTime,
                guestNotes, termsAcceptedAt, termsVersion, termsSnapshot, cancellationVersion,
                cancellationSnapshot, guestCancellationEnabled, cancellationDeadlineHours, paymentMethod,
                paymentInstructionsSnapshot, privacyNoticeVersion, List.of(), null);
    }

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
