package com.smartkey.owner;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

//outcome is RETURNED, PARTIALLY_WITHHELD or WITHHELD, the amount is only read for a partial withholding
public record SecurityDepositSettlement(
        @NotBlank String outcome,
        @DecimalMin("0.01") BigDecimal withheldAmount,
        @Size(max = 1000) String ownerNote) {
}
