package com.smartkey.pricing.web;

import java.math.BigDecimal;
import java.util.UUID;

import com.smartkey.pricing.domain.CabinExtra;
import com.smartkey.pricing.domain.ExtraMode;

public record ExtraResponse(UUID id, UUID cabinId, String name, String description, BigDecimal price, ExtraMode mode,
                            boolean active) {

    public static ExtraResponse from(CabinExtra extra) {
        return new ExtraResponse(extra.getId(), extra.getCabinId(), extra.getName(), extra.getDescription(),
                extra.getPrice(), extra.getMode(), extra.isActive());
    }
}
