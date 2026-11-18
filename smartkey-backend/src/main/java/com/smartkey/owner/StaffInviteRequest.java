package com.smartkey.owner;

import java.util.UUID;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record StaffInviteRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull UUID cabinId,
        @NotBlank @Pattern(regexp = "CLEANING|RESERVATIONS") String permission) {
}
