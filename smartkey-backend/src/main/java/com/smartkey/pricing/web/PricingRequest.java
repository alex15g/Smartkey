package com.smartkey.pricing.web;

import java.math.BigDecimal;

import com.smartkey.pricing.domain.PricingPolicy;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PricingRequest(
        @NotNull @Pattern(regexp = "[A-Z]{3}") String currency,
        @NotNull @DecimalMin("0.00") BigDecimal baseNightPrice,
        @DecimalMin("0.00") BigDecimal weekendNightPrice,
        @NotNull @DecimalMin("0.00") BigDecimal cleaningFee,
        @NotNull @DecimalMin("0.00") BigDecimal extraGuestFee,
        @Min(1) int includedGuests,
        @Min(1) int minNights,
        @Min(2) Integer longStayNights,
        @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal longStayDiscountPercent,
        @Min(0) @Max(365) Integer lastMinuteDays,
        @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal lastMinuteDiscountPercent,
        @Min(1) @Max(30) Integer gapMaxNights,
        @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal gapDiscountPercent) {

    //the new rules are optional, a missing percent means no discount
    public PricingPolicy toPolicy() {
        return new PricingPolicy(currency, baseNightPrice, weekendNightPrice, cleaningFee, extraGuestFee,
                includedGuests, minNights, longStayNights, longStayDiscountPercent, lastMinuteDays,
                lastMinuteDiscountPercent == null ? BigDecimal.ZERO : lastMinuteDiscountPercent, gapMaxNights,
                gapDiscountPercent == null ? BigDecimal.ZERO : gapDiscountPercent);
    }
}
