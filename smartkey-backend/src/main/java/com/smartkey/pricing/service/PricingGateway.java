package com.smartkey.pricing.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.smartkey.pricing.domain.PriceQuote;

//what other modules are allowed to ask from the pricing module
public interface PricingGateway {

    //empty when the cabin has no pricing configured yet
    Optional<PriceQuote> quote(UUID cabinId, Instant checkIn, Instant checkOut, int guests);
}
