package com.smartkey.calendar;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReservationHoldRequest(
        @NotNull UUID cabinId,
        @NotNull Instant startAt,
        @NotNull Instant endAt,
        Instant expiresAt,
        @NotBlank @Size(max = 300) String reason) {
}
