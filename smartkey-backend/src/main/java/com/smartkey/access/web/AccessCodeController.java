package com.smartkey.access.web;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.access.service.AccessCodeService;

@RestController
@RequestMapping("/api/reservations/{reservationId}/access-code")
public class AccessCodeController {

    private final AccessCodeService service;

    public AccessCodeController(AccessCodeService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<IssuedCodeResponse> issue(@PathVariable UUID reservationId,
                                                    @AuthenticationPrincipal Jwt jwt) {
        UUID ownerId = UUID.fromString(jwt.getSubject());
        return ResponseEntity.status(201).body(IssuedCodeResponse.from(service.issue(reservationId, ownerId)));
    }
}
