package com.smartkey.pricing.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.smartkey.pricing.domain.ExtraMode;
import com.smartkey.pricing.domain.PriceQuote;

public record QuoteResponse(
        String currency,
        int nights,
        List<Night> nightly,
        BigDecimal accommodation,
        BigDecimal longStayDiscount,
        BigDecimal lastMinuteDiscount,
        BigDecimal gapDiscount,
        BigDecimal couponDiscount,
        String couponCode,
        BigDecimal extraGuests,
        BigDecimal cleaningFee,
        List<Extra> extras,
        BigDecimal extrasTotal,
        BigDecimal total) {

    public record Night(LocalDate date, BigDecimal price) {
    }

    public record Extra(UUID id, String name, ExtraMode mode, BigDecimal unitPrice, int units, BigDecimal lineTotal) {
    }

    public static QuoteResponse from(PriceQuote quote) {
        List<Night> nights = quote.nightly().stream()
                .map(night -> new Night(night.date(), night.price()))
                .toList();
        List<Extra> extras = quote.extras().stream()
                .map(line -> new Extra(line.extraId(), line.name(), line.mode(), line.unitPrice(), line.units(),
                        line.lineTotal()))
                .toList();
        return new QuoteResponse(quote.currency(), quote.nights(), nights, quote.accommodation(),
                quote.longStayDiscount(), quote.lastMinuteDiscount(), quote.gapDiscount(), quote.couponDiscount(),
                quote.couponCode(), quote.extraGuests(), quote.cleaningFee(), extras, quote.extrasTotal(),
                quote.total());
    }
}
