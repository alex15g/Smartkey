package com.smartkey.reservation.web;

import java.time.Instant;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateReservationRequest(@NotBlank @Size(max = 160) String guestName,
                                       @NotBlank @Email @Size(max = 254) String guestEmail,
                                       @Min(1) int guestCount,
                                       @NotNull Instant checkIn,
                                       @NotNull Instant checkOut) {
}
