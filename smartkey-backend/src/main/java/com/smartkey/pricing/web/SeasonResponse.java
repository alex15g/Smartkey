package com.smartkey.pricing.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.smartkey.pricing.domain.Season;
import com.smartkey.pricing.domain.SeasonRule;

public record SeasonResponse(
        UUID id,
        String name,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal nightPrice,
        BigDecimal weekendNightPrice,
        Integer minNights) {

    public static SeasonResponse from(Season season) {
        SeasonRule rule = season.toRule();
        return new SeasonResponse(season.getId(), season.getName(), rule.startDate(), rule.endDate(),
                rule.nightPrice(), rule.weekendNightPrice(), rule.minNights());
    }
}
