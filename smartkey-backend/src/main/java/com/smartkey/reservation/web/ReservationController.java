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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.service.ReservationService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/reservations")
public class ReservationController {

    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ReservationResponse> create(@Valid @RequestBody CreateReservationRequest request) {
        Reservation created = service.create(request.toCommand());
        return ResponseEntity.created(URI.create("/api/reservations/" + created.getId()))
                .body(ReservationResponse.from(created));
    }

    @PostMapping("/manual")
    public ResponseEntity<ReservationResponse> createManual(@Valid @RequestBody CreateReservationRequest request,
                                                             @AuthenticationPrincipal Jwt jwt) {
        Reservation created = service.createManualForOwner(request.toManualCommand(), ownerId(jwt));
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
