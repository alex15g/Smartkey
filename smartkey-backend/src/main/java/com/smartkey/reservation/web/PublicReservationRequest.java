package com.smartkey.reservation.web;

import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.smartkey.reservation.domain.OfflinePaymentMethod;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PublicReservationRequest(
        @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") @Size(max = 140) String propertySlug,
        @NotNull UUID cabinId,
        @NotBlank @Size(max = 160) String guestName,
        @NotBlank @Email @Size(max = 254) String guestEmail,
        @Min(1) int guestCount,
        @NotNull Instant checkIn,
        @NotNull Instant checkOut,
        LocalTime estimatedArrivalTime,
        @Size(max = 2000) String guestNotes,
        @NotNull OfflinePaymentMethod paymentMethod,
        @NotBlank @Size(max = 80) String termsVersion,
        @NotBlank @Size(max = 80) String cancellationPolicyVersion,
        boolean termsAccepted,
        boolean cancellationPolicyAccepted,
        boolean privacyAccepted,
        @Size(max = 20) List<@NotNull UUID> extraIds,
        @Size(max = 40) String couponCode) {

    @AssertTrue(message = "privacy notice must be accepted")
    public boolean isPrivacyAccepted() { return privacyAccepted; }

    @AssertTrue(message = "terms must be accepted")
    public boolean isTermsAccepted() { return termsAccepted; }

    @AssertTrue(message = "cancellation policy must be accepted")
    public boolean isCancellationPolicyAccepted() { return cancellationPolicyAccepted; }
}
