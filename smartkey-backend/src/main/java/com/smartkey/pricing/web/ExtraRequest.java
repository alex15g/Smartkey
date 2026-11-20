package com.smartkey.pricing.web;

import java.math.BigDecimal;
import java.util.UUID;

import com.smartkey.pricing.domain.ExtraMode;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

//a missing cabinId offers the extra for every cabin of the property, a missing active means switched on
public record ExtraRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 500) String description,
        @NotNull @DecimalMin("0.00") @DecimalMax("99999999.99") BigDecimal price,
        @NotNull ExtraMode mode,
        UUID cabinId,
        Boolean active) {

    public boolean isActive() {
        return active == null || active;
    }
}
