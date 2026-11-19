package com.smartkey.payment;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

//the currency is only needed while the reservation has no price yet
public record ReservationPriceRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal totalPrice,
                                      @Pattern(regexp = "[A-Z]{3}") String currency) {
}
