package com.smartkey.pricing.domain;

import java.math.BigDecimal;

//base rules of a cabin, weekend means friday and saturday nights
//a null lastMinuteDays or gapMaxNights switches that rule off
public record PricingPolicy(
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

    //a policy without last-minute and gap rules
    public PricingPolicy(String currency, BigDecimal baseNightPrice, BigDecimal weekendNightPrice,
                         BigDecimal cleaningFee, BigDecimal extraGuestFee, int includedGuests, int minNights,
                         Integer longStayNights, BigDecimal longStayDiscountPercent) {
        this(currency, baseNightPrice, weekendNightPrice, cleaningFee, extraGuestFee, includedGuests, minNights,
                longStayNights, longStayDiscountPercent, null, BigDecimal.ZERO, null, BigDecimal.ZERO);
    }
}
