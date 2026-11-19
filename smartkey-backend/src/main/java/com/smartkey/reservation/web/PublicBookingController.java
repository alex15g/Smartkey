package com.smartkey.reservation.web;

import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.reservation.service.PublicBookingResult;
import com.smartkey.reservation.service.PublicBookingService;
import com.smartkey.security.ratelimit.ClientAddressResolver;
import com.smartkey.security.ratelimit.RateLimitProperties;
import com.smartkey.security.ratelimit.RateLimitService;

@RestController
@RequestMapping("/api/public/properties/{slug}/reservations")
public class PublicBookingController {

    private final PublicBookingService bookings;
    private final RateLimitService rateLimits;
    private final RateLimitProperties rateLimitProperties;
    private final ClientAddressResolver clientAddresses;

    public PublicBookingController(PublicBookingService bookings, RateLimitService rateLimits,
                                   RateLimitProperties rateLimitProperties, ClientAddressResolver clientAddresses) {
        this.bookings = bookings;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
        this.clientAddresses = clientAddresses;
    }

    @PostMapping
    public ResponseEntity<PublicReservationResponse> create(@PathVariable String slug,
            @Valid @RequestBody PublicReservationRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest servletRequest) {
        rateLimits.check("booking-ip", clientAddresses.resolve(servletRequest),
                rateLimitProperties.bookingPerIp(), rateLimitProperties.window());
        rateLimits.check("booking-cabin", request.cabinId().toString(),
                rateLimitProperties.bookingPerCabin(), rateLimitProperties.window());
        PublicBookingResult created = bookings.create(slug, request, idempotencyKey);
        return ResponseEntity.created(URI.create("/api/reservations/" + created.reservation().getId()))
                .cacheControl(CacheControl.noStore()).body(PublicReservationResponse.from(created));
    }
}
