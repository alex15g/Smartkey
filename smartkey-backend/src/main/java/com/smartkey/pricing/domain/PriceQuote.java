package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

//couponId and couponCode are null when no coupon was applied
public record PriceQuote(
        String currency,
        int nights,
        List<NightPrice> nightly,
        BigDecimal accommodation,
        BigDecimal longStayDiscount,
        BigDecimal lastMinuteDiscount,
        BigDecimal gapDiscount,
        BigDecimal couponDiscount,
        BigDecimal extraGuests,
        BigDecimal cleaningFee,
        List<ExtraLine> extras,
        BigDecimal extrasTotal,
        UUID couponId,
        String couponCode,
        BigDecimal total) {
}
