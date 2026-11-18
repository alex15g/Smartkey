package com.smartkey.pricing.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.pricing.domain.Season;
import com.smartkey.pricing.service.PricingConfigService;
import com.smartkey.owner.OwnerAuditService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/cabins/{cabinId}")
public class PricingController {

    private final PricingConfigService service;
    private final OwnerAuditService audit;

    public PricingController(PricingConfigService service, OwnerAuditService audit) {
        this.service = service;
        this.audit = audit;
    }

    @PutMapping("/pricing")
    public PricingResponse savePricing(@PathVariable UUID cabinId, @Valid @RequestBody PricingRequest request,
                                       @AuthenticationPrincipal Jwt jwt) {
        PricingResponse response = PricingResponse.from(service.save(cabinId, ownerId(jwt), request.toPolicy()));
        audit.record(ownerId(jwt), "PRICING_UPDATED", "CABIN", cabinId, "pricing policy updated");
        return response;
    }

    @GetMapping("/pricing")
    public PricingResponse getPricing(@PathVariable UUID cabinId, @AuthenticationPrincipal Jwt jwt) {
        return PricingResponse.from(service.get(cabinId, ownerId(jwt)));
    }

    @PostMapping("/seasons")
    public ResponseEntity<SeasonResponse> addSeason(@PathVariable UUID cabinId,
                                                    @Valid @RequestBody SeasonRequest request,
                                                    @AuthenticationPrincipal Jwt jwt) {
        Season created = service.addSeason(cabinId, ownerId(jwt), request.name(), request.toRule());
        audit.record(ownerId(jwt), "SEASON_CREATED", "SEASON", created.getId(), "cabin=" + cabinId);
        return ResponseEntity.created(URI.create("/api/cabins/" + cabinId + "/seasons/" + created.getId()))
                .body(SeasonResponse.from(created));
    }

    @GetMapping("/seasons")
    public List<SeasonResponse> listSeasons(@PathVariable UUID cabinId, @AuthenticationPrincipal Jwt jwt) {
        return service.listSeasons(cabinId, ownerId(jwt)).stream().map(SeasonResponse::from).toList();
    }

    @DeleteMapping("/seasons/{seasonId}")
    public ResponseEntity<Void> deleteSeason(@PathVariable UUID cabinId, @PathVariable UUID seasonId,
                                             @AuthenticationPrincipal Jwt jwt) {
        service.deleteSeason(cabinId, seasonId, ownerId(jwt));
        audit.record(ownerId(jwt), "SEASON_DELETED", "SEASON", seasonId, "cabin=" + cabinId);
        return ResponseEntity.noContent().build();
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
