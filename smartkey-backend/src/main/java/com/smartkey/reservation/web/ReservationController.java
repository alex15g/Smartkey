package com.smartkey.reservation.web;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PutMapping;
import com.smartkey.security.ratelimit.ClientAddressResolver;
import com.smartkey.security.ratelimit.RateLimitProperties;
import com.smartkey.security.ratelimit.RateLimitService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.service.ReservationService;
import com.smartkey.reservation.web.UpdateReservationRequest;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/reservations")
public class ReservationController {

    private final ReservationService service;
    private final RateLimitService rateLimits;
    private final RateLimitProperties rateLimitProperties;
    private final ClientAddressResolver clientAddresses;

    public ReservationController(ReservationService service, RateLimitService rateLimits,
                                 RateLimitProperties rateLimitProperties, ClientAddressResolver clientAddresses) {
        this.service = service;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
        this.clientAddresses = clientAddresses;
    }

    @PostMapping
    public ResponseEntity<ReservationResponse> create(@Valid @RequestBody CreateReservationRequest request,
                                                       @RequestHeader(value = "Idempotency-Key", required = false)
                                                       String idempotencyKey,
                                                       HttpServletRequest servletRequest) {
        rateLimits.check("booking-ip", clientAddresses.resolve(servletRequest),
                rateLimitProperties.bookingPerIp(), rateLimitProperties.window());
        rateLimits.check("booking-cabin", request.cabinId().toString(),
                rateLimitProperties.bookingPerCabin(), rateLimitProperties.window());
        Reservation created = service.create(request.toCommand(), idempotencyKey, "public:" +
                request.guestEmail().trim().toLowerCase(java.util.Locale.ROOT));
        return ResponseEntity.created(URI.create("/api/reservations/" + created.getId()))
                .body(ReservationResponse.from(created));
    }

    @PostMapping("/manual")
    public ResponseEntity<ReservationResponse> createManual(@Valid @RequestBody CreateReservationRequest request,
                                                             @RequestHeader(value = "Idempotency-Key", required = false)
                                                             String idempotencyKey,
                                                             @AuthenticationPrincipal Jwt jwt) {
        Reservation created = service.createManualForOwner(request.toManualCommand(), ownerId(jwt),
                idempotencyKey, "owner:" + ownerId(jwt));
        return ResponseEntity.created(URI.create("/api/reservations/" + created.getId()))
                .body(ReservationResponse.from(created));
    }

    @GetMapping("/{id}")
    public ReservationResponse get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return ReservationResponse.from(service.getForOwner(id, ownerId(jwt)));
    }

    @PostMapping("/{id}/confirm")
    public ReservationResponse confirm(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return ReservationResponse.from(service.confirmForOwner(id, ownerId(jwt)));
    }

    @PutMapping("/{id}")
    public ReservationResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateReservationRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        return ReservationResponse.from(service.updateForOwner(id, ownerId(jwt), request.guestName(),
                request.guestEmail(), request.guestCount(), request.checkIn(), request.checkOut()));
    }

    @PostMapping("/{id}/cancel")
    public ReservationResponse cancel(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return ReservationResponse.from(service.cancelForOwner(id, ownerId(jwt)));
    }

    @GetMapping
    public List<ReservationResponse> list(@RequestParam UUID cabinId,
                                          @RequestParam Instant from,
                                          @RequestParam Instant to,
                                          @AuthenticationPrincipal Jwt jwt) {
        return service.findInRangeForOwner(cabinId, from, to, ownerId(jwt))
                .stream().map(ReservationResponse::from).toList();
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
