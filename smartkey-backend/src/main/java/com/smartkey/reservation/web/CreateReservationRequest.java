package com.smartkey.reservation.web;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.reservation.domain.ReservationSource;
import com.smartkey.reservation.service.CreateReservationCommand;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateReservationRequest(
        @NotNull UUID cabinId,
        @NotBlank @Size(max = 160) String guestName,
        @NotBlank @Email @Size(max = 254) String guestEmail,
        @Min(1) int guestCount,
        @NotNull Instant checkIn,
        @NotNull Instant checkOut) {

    // Public website booking is a request and therefore starts as PENDING.
    public CreateReservationCommand toCommand() {
        return new CreateReservationCommand(cabinId, guestName, guestEmail, guestCount,
                checkIn, checkOut, ReservationSource.DIRECT);
    }

    // Authenticated owner-portal booking is confirmed immediately.
    public CreateReservationCommand toManualCommand() {
        return new CreateReservationCommand(cabinId, guestName, guestEmail, guestCount,
                checkIn, checkOut, ReservationSource.MANUAL);
    }

    //the owner enters a stay that was imported from an external calendar
    public CreateReservationCommand toImportedCommand() {
        return new CreateReservationCommand(cabinId, guestName, guestEmail, guestCount,
                checkIn, checkOut, ReservationSource.AIRBNB_ICAL);
    }
}
