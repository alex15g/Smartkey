package com.smartkey.owner;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;

public record IncidentUpdate(@NotBlank String status, UUID contactId) {
}
