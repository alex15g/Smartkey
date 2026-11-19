package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.util.List;

public record PriceQuote(
        String currency,
        int nights,
        List<NightPrice> nightly,
        BigDecimal accommodation,
        BigDecimal longStayDiscount,
        BigDecimal lastMinuteDiscount,
        BigDecimal gapDiscount,
        BigDecimal extraGuests,
        BigDecimal cleaningFee,
        BigDecimal total) {
}
