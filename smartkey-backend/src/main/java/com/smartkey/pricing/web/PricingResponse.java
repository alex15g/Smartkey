package com.smartkey.pricing.web;

import java.math.BigDecimal;
import java.util.UUID;

import com.smartkey.pricing.domain.CabinPricing;
import com.smartkey.pricing.domain.PricingPolicy;

public record PricingResponse(
        UUID cabinId,
        String currency,
        BigDecimal baseNightPrice,
        BigDecimal weekendNightPrice,
        BigDecimal cleaningFee,
        BigDecimal extraGuestFee,
        int includedGuests,
        int minNights,
        Integer longStayNights,
        BigDecimal longStayDiscountPercent,
        Integer lastMinuteDays,
        BigDecimal lastMinuteDiscountPercent,
        Integer gapMaxNights,
        BigDecimal gapDiscountPercent) {

    public static PricingResponse from(CabinPricing pricing) {
        PricingPolicy policy = pricing.toPolicy();
        return new PricingResponse(pricing.getCabinId(), policy.currency(), policy.baseNightPrice(),
                policy.weekendNightPrice(), policy.cleaningFee(), policy.extraGuestFee(),
                policy.includedGuests(), policy.minNights(), policy.longStayNights(),
                policy.longStayDiscountPercent(), policy.lastMinuteDays(), policy.lastMinuteDiscountPercent(),
                policy.gapMaxNights(), policy.gapDiscountPercent());
    }
}
