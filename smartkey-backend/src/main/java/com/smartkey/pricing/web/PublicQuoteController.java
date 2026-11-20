package com.smartkey.pricing.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.pricing.service.PricingQuoteService;
import com.smartkey.security.ratelimit.ClientAddressResolver;
import com.smartkey.security.ratelimit.RateLimitProperties;
import com.smartkey.security.ratelimit.RateLimitService;
import com.smartkey.shared.error.NotFoundException;

import jakarta.servlet.http.HttpServletRequest;

//open to guests, the public site shows the price before booking
@RestController
@RequestMapping("/api/public/cabins/{cabinId}")
public class PublicQuoteController {

    private final PricingQuoteService service;
    private final CabinRepository cabins;
    private final RateLimitService rateLimits;
    private final RateLimitProperties rateLimitProperties;
    private final ClientAddressResolver clientAddresses;

    public PublicQuoteController(PricingQuoteService service, CabinRepository cabins, RateLimitService rateLimits,
                                 RateLimitProperties rateLimitProperties, ClientAddressResolver clientAddresses) {
        this.service = service;
        this.cabins = cabins;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
        this.clientAddresses = clientAddresses;
    }

    @GetMapping("/quote")
    public QuoteResponse quote(@PathVariable UUID cabinId,
                               @RequestParam Instant checkIn,
                               @RequestParam Instant checkOut,
                               @RequestParam int guests,
                               @RequestParam(required = false) List<UUID> extras,
                               @RequestParam(required = false) String coupon,
                               HttpServletRequest request) {
        cabins.findPublicById(cabinId).orElseThrow(() -> new NotFoundException("cabin not found"));
        //only a quote with a code can be used to guess codes, so only that one is limited
        if (coupon != null && !coupon.isBlank()) {
            rateLimits.check("quote-coupon", clientAddresses.resolve(request),
                    rateLimitProperties.bookingPerIp(), rateLimitProperties.window());
        }
        return QuoteResponse.from(service.quoteRequired(cabinId, checkIn, checkOut, guests,
                extras == null ? List.of() : extras, coupon));
    }
}
