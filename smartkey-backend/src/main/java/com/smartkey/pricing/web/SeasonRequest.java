package com.smartkey.pricing.web;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.smartkey.pricing.domain.SeasonRule;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SeasonRequest(
        @NotBlank @Size(max = 80) String name,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @NotNull @DecimalMin("0.00") BigDecimal nightPrice,
        @DecimalMin("0.00") BigDecimal weekendNightPrice,
        @Min(1) Integer minNights) {

    public SeasonRule toRule() {
        return new SeasonRule(startDate, endDate, nightPrice, weekendNightPrice, minNights);
    }
}
