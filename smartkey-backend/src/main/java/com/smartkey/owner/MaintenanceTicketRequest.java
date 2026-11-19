package com.smartkey.owner;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record MaintenanceTicketRequest(
        @NotNull UUID cabinId,
        @NotBlank @Size(max = 160) String title,
        @NotBlank @Size(max = 80) String category,
        @Size(max = 2000) String description,
        @DecimalMin("0.00") BigDecimal cost,
        @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
        @NotNull LocalDate openedAt,
        UUID contactId) {
}
