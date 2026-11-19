package com.smartkey.owner;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record IncidentRequest(
        @NotNull UUID cabinId,
        UUID cleaningTaskId,
        @NotBlank @Size(max = 160) String title,
        @Size(max = 2000) String description) {
}
