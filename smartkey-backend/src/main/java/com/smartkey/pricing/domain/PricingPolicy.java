package com.smartkey.pricing.domain;

import java.math.BigDecimal;

//base rules of a cabin, weekend means friday and saturday nights
public record PricingPolicy(
        String currency,
        BigDecimal baseNightPrice,
        BigDecimal weekendNightPrice,
        BigDecimal cleaningFee,
        BigDecimal extraGuestFee,
        int includedGuests,
        int minNights,
        Integer longStayNights,
        BigDecimal longStayDiscountPercent) {
}
