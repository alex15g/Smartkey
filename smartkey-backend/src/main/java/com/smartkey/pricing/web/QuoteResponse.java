package com.smartkey.pricing.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.smartkey.pricing.domain.PriceQuote;

public record QuoteResponse(
        String currency,
        int nights,
        List<Night> nightly,
        BigDecimal accommodation,
        BigDecimal longStayDiscount,
        BigDecimal lastMinuteDiscount,
        BigDecimal gapDiscount,
        BigDecimal extraGuests,
        BigDecimal cleaningFee,
        BigDecimal total) {

    public record Night(LocalDate date, BigDecimal price) {
    }

    public static QuoteResponse from(PriceQuote quote) {
        List<Night> nights = quote.nightly().stream()
                .map(night -> new Night(night.date(), night.price()))
                .toList();
        return new QuoteResponse(quote.currency(), quote.nights(), nights, quote.accommodation(),
                quote.longStayDiscount(), quote.lastMinuteDiscount(), quote.gapDiscount(), quote.extraGuests(),
                quote.cleaningFee(), quote.total());
    }
}
