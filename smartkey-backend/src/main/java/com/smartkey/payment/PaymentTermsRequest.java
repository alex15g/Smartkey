package com.smartkey.payment;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

//a null value clears the field, the request replaces all three terms
public record PaymentTermsRequest(@DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal depositAmount,
                                  Instant depositDueAt,
                                  Instant balanceDueAt) {
}
