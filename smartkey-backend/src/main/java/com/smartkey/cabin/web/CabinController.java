package com.smartkey.cabin.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.service.CabinService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/cabins")
public class CabinController {

    private final CabinService service;

    public CabinController(CabinService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<CabinResponse> create(@Valid @RequestBody CabinRequest request,
                                                @AuthenticationPrincipal Jwt jwt) {
        Cabin created = service.createForOwner(ownerId(jwt), request.name(), request.description(), request.capacity(),
                request.houseRules(), request.facilities(), request.featured());
        return ResponseEntity.created(URI.create("/api/cabins/" + created.getId()))
                .body(CabinResponse.from(created));
    }

    @GetMapping
    public List<CabinResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.findAllForOwner(ownerId(jwt)).stream().map(CabinResponse::from).toList();
    }

    @GetMapping("/{id}")
    public CabinResponse get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return CabinResponse.from(service.getByIdForOwner(id, ownerId(jwt)));
    }

    @PostMapping("/{id}/deactivate")
    public CabinResponse deactivate(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return CabinResponse.from(service.deactivateForOwner(id, ownerId(jwt)));
    }

    @PutMapping("/{id}")
    public CabinResponse update(@PathVariable UUID id, @Valid @RequestBody CabinRequest request,
                                @AuthenticationPrincipal Jwt jwt) {
        return CabinResponse.from(service.updateForOwner(ownerId(jwt), id, request.name(), request.description(),
                request.capacity(), request.houseRules(), request.facilities() == null
                        ? java.util.List.of() : request.facilities(), request.featured(), request.instantBooking()));
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
