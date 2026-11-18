package com.smartkey.property.web;

import java.time.LocalTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateOwnerPropertyProfileRequest(
        @NotBlank @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") @Size(max = 140) String slug,
        @NotBlank @Size(max = 120) String name,
        @Size(max = 4000) String description,
        @NotBlank @Size(max = 300) String location,
        @Email @Size(max = 254) String publicEmail,
        @Size(max = 40) String publicPhone,
        boolean publicVisible,
        @NotNull LocalTime checkInTime,
        @NotNull LocalTime checkOutTime,
        @NotBlank @Size(max = 80) String timezone,
        @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
        @NotBlank @Size(max = 80) String termsVersion,
        @NotBlank @Size(max = 6000) String termsText,
        @NotBlank @Size(max = 80) String cancellationPolicyVersion,
        @NotBlank @Size(max = 6000) String cancellationPolicy,
        boolean guestCancellationEnabled,
        @Min(0) int cancellationDeadlineHours,
        @NotNull @Size(min = 3, max = 3) List<@Valid PaymentMethodSetting> paymentMethods) {

    public record PaymentMethodSetting(@NotBlank @Pattern(regexp = "CASH|BANK_TRANSFER|REVOLUT") String method,
                                       boolean enabled, @Size(max = 2000) String instructions) { }
}
