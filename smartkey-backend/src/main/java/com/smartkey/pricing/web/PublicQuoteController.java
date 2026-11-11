package com.smartkey.pricing.web;

import java.time.Instant;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.pricing.service.PricingQuoteService;

//open to guests, the public site shows the price before booking
@RestController
@RequestMapping("/api/public/cabins/{cabinId}")
public class PublicQuoteController {

    private final PricingQuoteService service;

    public PublicQuoteController(PricingQuoteService service) {
        this.service = service;
    }

    @GetMapping("/quote")
    public QuoteResponse quote(@PathVariable UUID cabinId,
                               @RequestParam Instant checkIn,
                               @RequestParam Instant checkOut,
                               @RequestParam int guests) {
        return QuoteResponse.from(service.quoteRequired(cabinId, checkIn, checkOut, guests));
    }
}
