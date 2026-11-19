package com.smartkey.privacy;

import java.time.Clock;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.reservation.web.ReservationResponse;

@RestController
@RequestMapping("/api/reservations")
public class GuestAnonymizationController {

    private final GuestAnonymizationService service;
    private final Clock clock;

    public GuestAnonymizationController(GuestAnonymizationService service, Clock clock) {
        this.service = service;
        this.clock = clock;
    }

    @PostMapping("/{id}/anonymize")
    public ResponseEntity<ReservationResponse> anonymize(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        var reservation = service.anonymizeForOwner(id, UUID.fromString(jwt.getSubject()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ReservationResponse.from(reservation, clock.instant()));
    }
}
