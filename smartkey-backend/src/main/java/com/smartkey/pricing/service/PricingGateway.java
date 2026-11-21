package com.smartkey.pricing.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartkey.pricing.domain.PriceQuote;

//what other modules are allowed to ask from the pricing module
public interface PricingGateway {

    //empty when the cabin has no pricing configured yet
    Optional<PriceQuote> quote(UUID cabinId, Instant checkIn, Instant checkOut, int guests);

    //the same quote with the extras the guest picked and an optional coupon code
    //an extra or a coupon that cannot be used is refused with a business rule error
    Optional<PriceQuote> quote(UUID cabinId, Instant checkIn, Instant checkOut, int guests, List<UUID> extraIds,
                               String couponCode);

    //counts one use of the coupon, refused when the coupon cannot be used any more
    void redeemCoupon(UUID couponId, UUID cabinId);

    //copies the selected extras of a quote to the reservation
    void recordExtras(UUID reservationId, PriceQuote quote);

    boolean hasExtras(UUID reservationId);

    //lowest nightly price the cabin can have now (base, weekend and seasons that are not over), no discounts
    //empty when the cabin has no pricing configured yet
    Optional<StartingPrice> startingPrice(UUID cabinId);

    record StartingPrice(BigDecimal nightPrice, String currency) { }
}
