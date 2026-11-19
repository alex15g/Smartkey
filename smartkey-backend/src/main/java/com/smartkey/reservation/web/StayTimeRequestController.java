package com.smartkey.reservation.web;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.reservation.domain.StayTimeRequestStatus;
import com.smartkey.reservation.service.StayTimeRequestService;

import jakarta.validation.Valid;

//owner side of the early check-in and late check-out requests
@RestController
@RequestMapping("/api")
public class StayTimeRequestController {

    private final StayTimeRequestService service;

    public StayTimeRequestController(StayTimeRequestService service) {
        this.service = service;
    }

    @GetMapping("/stay-time-requests")
    public List<StayTimeRequestResponse> list(@RequestParam(required = false) StayTimeRequestStatus status,
                                              @AuthenticationPrincipal Jwt jwt) {
        return service.listForOwner(ownerId(jwt), status).stream().map(StayTimeRequestResponse::from).toList();
    }

    @PostMapping("/reservations/{reservationId}/stay-time-requests/{requestId}/approve")
    public StayTimeRequestResponse approve(@PathVariable UUID reservationId, @PathVariable UUID requestId,
                                           @AuthenticationPrincipal Jwt jwt) {
        return StayTimeRequestResponse.from(service.approve(ownerId(jwt), reservationId, requestId));
    }

    @PostMapping("/reservations/{reservationId}/stay-time-requests/{requestId}/reject")
    public StayTimeRequestResponse reject(@PathVariable UUID reservationId, @PathVariable UUID requestId,
                                          @Valid @RequestBody StayTimeDecisionRequest request,
                                          @AuthenticationPrincipal Jwt jwt) {
        return StayTimeRequestResponse.from(service.reject(ownerId(jwt), reservationId, requestId,
                request.reason()));
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
