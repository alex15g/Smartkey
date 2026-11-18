package com.smartkey.calendar;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CalendarBlockRequest(@NotNull Instant startAt, @NotNull Instant endAt,
                                   @NotBlank @Size(max = 300) String reason) {
}
