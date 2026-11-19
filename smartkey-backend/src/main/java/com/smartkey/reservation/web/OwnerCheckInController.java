package com.smartkey.reservation.web;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.reservation.service.GuestCheckInService;

//lets the owner see whether the guest completed the online check-in
@RestController
@RequestMapping("/api/reservations/{id}/check-in")
public class OwnerCheckInController {

    private final GuestCheckInService checkIns;

    public OwnerCheckInController(GuestCheckInService checkIns) {
        this.checkIns = checkIns;
    }

    @GetMapping
    public ResponseEntity<GuestCheckInService.GuestCheckIn> get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        var checkIn = checkIns.findForOwner(UUID.fromString(jwt.getSubject()), id);
        return checkIn == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(checkIn);
    }
}
