package com.smartkey.reservation.web;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.CacheControl;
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
import com.smartkey.reservation.service.PublicBookingResult;
import com.smartkey.reservation.service.PublicBookingService;
import com.smartkey.owner.OwnerAuditService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/reservations")
public class ReservationController {

    private final ReservationService service;
    private final RateLimitService rateLimits;
    private final RateLimitProperties rateLimitProperties;
    private final ClientAddressResolver clientAddresses;
    private final PublicBookingService publicBookings;
    private final OwnerAuditService audit;
    private final Clock clock;

    public ReservationController(ReservationService service, RateLimitService rateLimits,
                                 RateLimitProperties rateLimitProperties, ClientAddressResolver clientAddresses,
                                 PublicBookingService publicBookings, OwnerAuditService audit, Clock clock) {
        this.service = service;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
        this.clientAddresses = clientAddresses;
        this.publicBookings = publicBookings;
        this.audit = audit;
        this.clock = clock;
    }

    @PostMapping
    public ResponseEntity<PublicReservationResponse> create(@Valid @RequestBody PublicReservationRequest request,
                                                       @RequestHeader(value = "Idempotency-Key", required = false)
                                                       String idempotencyKey,
                                                       HttpServletRequest servletRequest) {
        rateLimits.check("booking-ip", clientAddresses.resolve(servletRequest),
                rateLimitProperties.bookingPerIp(), rateLimitProperties.window());
        rateLimits.check("booking-cabin", request.cabinId().toString(),
                rateLimitProperties.bookingPerCabin(), rateLimitProperties.window());
        PublicBookingResult created = publicBookings.create(request.propertySlug(), request, idempotencyKey);
        return ResponseEntity.created(URI.create("/api/reservations/" + created.reservation().getId()))
                .cacheControl(CacheControl.noStore()).body(PublicReservationResponse.from(created));
    }

    @PostMapping("/manual")
    public ResponseEntity<ReservationResponse> createManual(@Valid @RequestBody CreateReservationRequest request,
                                                             @RequestHeader(value = "Idempotency-Key", required = false)
                                                             String idempotencyKey,
                                                             @AuthenticationPrincipal Jwt jwt) {
        Reservation created = service.createManualForOwner(request.toManualCommand(), ownerId(jwt),
                idempotencyKey, "owner:" + ownerId(jwt));
        audit.record(ownerId(jwt), "RESERVATION_CREATED", "RESERVATION", created.getId(), "source=MANUAL");
        return ResponseEntity.created(URI.create("/api/reservations/" + created.getId()))
                .body(ReservationResponse.from(created));
    }

    @GetMapping("/{id}")
    public ReservationResponse get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return ReservationResponse.from(service.getForOwner(id, ownerId(jwt)), clock.instant());
    }

    @GetMapping("/{id}/history")
    public List<Map<String, Object>> history(@PathVariable UUID id, @RequestParam(defaultValue = "100") int limit,
                                             @AuthenticationPrincipal Jwt jwt) {
        //404 for a reservation of another owner
        service.getForOwner(id, ownerId(jwt));
        return audit.listForReservation(ownerId(jwt), id, limit);
    }

    @PostMapping("/{id}/confirm")
    public ReservationResponse confirm(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        var reservation = service.confirmForOwner(id, ownerId(jwt));
        audit.record(ownerId(jwt), "RESERVATION_CONFIRMED", "RESERVATION", id, "status=" + reservation.getStatus());
        return ReservationResponse.from(reservation, clock.instant());
    }

    @PutMapping("/{id}")
    public ReservationResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateReservationRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        var reservation = service.updateForOwner(id, ownerId(jwt), request.guestName(),
                request.guestEmail(), request.guestCount(), request.checkIn(), request.checkOut());
        audit.record(ownerId(jwt), "RESERVATION_UPDATED", "RESERVATION", id,
                "guestCount=" + reservation.getGuestCount() + "; dates updated");
        return ReservationResponse.from(reservation, clock.instant());
    }

    @PostMapping("/{id}/extend")
    public ReservationExtensionResponse extend(@PathVariable UUID id, @Valid @RequestBody ExtendReservationRequest request,
                                               @AuthenticationPrincipal Jwt jwt) {
        var extension = service.extendForOwner(id, ownerId(jwt), request.days());
        audit.record(ownerId(jwt), "RESERVATION_EXTENDED", "RESERVATION", id, "days=" + request.days()
                + "; checkOut=" + extension.reservation().getCheckOutAt()
                + "; priceRecalculated=" + extension.priceRecalculated());
        return new ReservationExtensionResponse(ReservationResponse.from(extension.reservation(), clock.instant()),
                extension.priceRecalculated());
    }

    @PostMapping("/{id}/cancel")
    public ReservationResponse cancel(@PathVariable UUID id,
                                      @RequestBody(required = false) ReservationDecisionRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        var reservation = service.cancelForOwner(id, ownerId(jwt), request == null ? null : request.reason());
        audit.record(ownerId(jwt), "RESERVATION_CANCELLED", "RESERVATION", id, "status=" + reservation.getStatus());
        return ReservationResponse.from(reservation, clock.instant());
    }

    @PostMapping("/{id}/reject")
    public ReservationResponse reject(@PathVariable UUID id, @Valid @RequestBody ReservationDecisionRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        var reservation = service.rejectForOwner(id, ownerId(jwt), request.reason());
        audit.record(ownerId(jwt), "RESERVATION_REJECTED", "RESERVATION", id, "status=" + reservation.getStatus());
        return ReservationResponse.from(reservation, clock.instant());
    }

    @PutMapping("/{id}/note")
    public ReservationResponse updateNote(@PathVariable UUID id, @Valid @RequestBody ReservationNoteRequest request,
                                          @AuthenticationPrincipal Jwt jwt) {
        var reservation = service.updateOwnerNote(id, ownerId(jwt), request.note());
        audit.record(ownerId(jwt), "RESERVATION_NOTE_UPDATED", "RESERVATION", id, "owner note updated");
        return ReservationResponse.from(reservation, clock.instant());
    }

    @GetMapping
    public List<ReservationResponse> list(@RequestParam UUID cabinId,
                                          @RequestParam Instant from,
                                          @RequestParam Instant to,
                                          @AuthenticationPrincipal Jwt jwt) {
        return service.findInRangeForOwner(cabinId, from, to, ownerId(jwt))
                .stream().map(r -> ReservationResponse.from(r, clock.instant())).toList();
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
