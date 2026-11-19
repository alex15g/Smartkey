package com.smartkey.payment;

import java.math.BigDecimal;
import java.time.Instant;

import com.smartkey.reservation.domain.OfflinePaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RefundRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount,
                            @NotNull OfflinePaymentMethod method,
                            @NotNull Instant refundedAt,
                            @Size(max = 500) String note) {
}
