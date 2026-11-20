package com.smartkey.owner;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RecurringTaskRequest(
        @NotNull UUID cabinId,
        @NotBlank @Size(max = 160) String title,
        @NotBlank @Size(max = 80) String category,
        @Size(max = 2000) String description,
        UUID contactId,
        @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
        @NotNull @Min(1) @Max(366) Integer intervalDays,
        @NotNull LocalDate nextDueDate) {
}
