package com.smartkey.pricing.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.smartkey.pricing.domain.CouponType;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

//a missing cabinId means the whole property, missing dates mean no limit, a missing maxUses means unlimited
public record CouponRequest(
        @NotNull @Pattern(regexp = "\\s*[A-Za-z0-9_-]{3,40}\\s*") String code,
        @NotNull CouponType type,
        @NotNull @DecimalMin("0.01") @DecimalMax("99999999.99") BigDecimal value,
        LocalDate validFrom,
        LocalDate validTo,
        @Min(1) Integer maxUses,
        UUID cabinId,
        Boolean active) {

    public boolean isActive() {
        return active == null || active;
    }
}
