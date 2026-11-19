package com.smartkey.owner;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record MaintenanceTicketUpdate(
        @NotBlank String status,
        @Size(max = 2000) String description,
        @DecimalMin("0.00") BigDecimal cost,
        UUID contactId) {
}
