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
import com.smartkey.owner.OwnerAuditService;

@RestController
@RequestMapping("/api/reservations/{reservationId}/access-code")
public class AccessCodeController {

    private final AccessCodeService service;
    private final OwnerAuditService audit;

    public AccessCodeController(AccessCodeService service, OwnerAuditService audit) {
        this.service = service;
        this.audit = audit;
    }

    @PostMapping
    public ResponseEntity<IssuedCodeResponse> issue(@PathVariable UUID reservationId,
                                                    @AuthenticationPrincipal Jwt jwt) {
        UUID ownerId = UUID.fromString(jwt.getSubject());
        var issued = service.issue(reservationId, ownerId);
        audit.record(ownerId, "ACCESS_CODES_REISSUED", "RESERVATION", reservationId, "active codes replaced");
        return ResponseEntity.status(201).body(IssuedCodeResponse.from(issued));
    }
}
