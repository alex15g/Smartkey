package com.smartkey.payment;

import java.math.BigDecimal;
import java.time.Instant;

import com.smartkey.reservation.domain.OfflinePaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PaymentRequest(@NotNull @DecimalMin(value = "0.01") BigDecimal amount,
                             @NotNull OfflinePaymentMethod method,
                             @NotNull Instant receivedAt,
                             @Size(max = 500) String note) {
}
