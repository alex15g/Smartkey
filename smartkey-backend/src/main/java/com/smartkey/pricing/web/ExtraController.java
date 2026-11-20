package com.smartkey.pricing.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.pricing.domain.CabinExtra;
import com.smartkey.pricing.service.ExtraService;

import jakarta.validation.Valid;

//owner side of the optional extras, a switched off extra is kept for the history
@RestController
@RequestMapping("/api/extras")
public class ExtraController {

    private final ExtraService service;

    public ExtraController(ExtraService service) {
        this.service = service;
    }

    @GetMapping
    public List<ExtraResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(ownerId(jwt)).stream().map(ExtraResponse::from).toList();
    }

    @PostMapping
    public ResponseEntity<ExtraResponse> create(@Valid @RequestBody ExtraRequest request,
                                                @AuthenticationPrincipal Jwt jwt) {
        CabinExtra created = service.create(ownerId(jwt), request.cabinId(), request.name(), request.description(),
                request.price(), request.mode(), request.isActive());
        return ResponseEntity.created(URI.create("/api/extras/" + created.getId())).body(ExtraResponse.from(created));
    }

    @PutMapping("/{id}")
    public ExtraResponse update(@PathVariable UUID id, @Valid @RequestBody ExtraRequest request,
                                @AuthenticationPrincipal Jwt jwt) {
        return ExtraResponse.from(service.update(ownerId(jwt), id, request.cabinId(), request.name(),
                request.description(), request.price(), request.mode(), request.isActive()));
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
