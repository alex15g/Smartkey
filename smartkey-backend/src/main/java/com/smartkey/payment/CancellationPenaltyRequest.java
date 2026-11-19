package com.smartkey.payment;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

//an amount of 0 clears the penalty and its note
public record CancellationPenaltyRequest(@NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal amount,
                                         @Size(max = 500) String note) {
}
