package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.smartkey.shared.error.BusinessRuleException;

//end date is not included
public record SeasonRule(
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal nightPrice,
        BigDecimal weekendNightPrice,
        Integer minNights) {

    public SeasonRule {
        if (!endDate.isAfter(startDate)) {
            throw new BusinessRuleException("season end must be after season start");
        }
    }

    public boolean covers(LocalDate night) {
        return !night.isBefore(startDate) && night.isBefore(endDate);
    }
}
