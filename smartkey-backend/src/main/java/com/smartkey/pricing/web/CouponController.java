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

import com.smartkey.pricing.domain.Coupon;
import com.smartkey.pricing.service.CouponService;

import jakarta.validation.Valid;

//owner side of the promo codes, a coupon is switched off instead of deleted so the history stays
@RestController
@RequestMapping("/api/coupons")
public class CouponController {

    private final CouponService service;

    public CouponController(CouponService service) {
        this.service = service;
    }

    @GetMapping
    public List<CouponResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(ownerId(jwt)).stream().map(CouponResponse::from).toList();
    }

    @PostMapping
    public ResponseEntity<CouponResponse> create(@Valid @RequestBody CouponRequest request,
                                                 @AuthenticationPrincipal Jwt jwt) {
        Coupon created = service.create(ownerId(jwt), request.cabinId(), request.code(), request.type(),
                request.value(), request.validFrom(), request.validTo(), request.maxUses(), request.isActive());
        return ResponseEntity.created(URI.create("/api/coupons/" + created.getId()))
                .body(CouponResponse.from(created));
    }

    @PutMapping("/{id}")
    public CouponResponse update(@PathVariable UUID id, @Valid @RequestBody CouponRequest request,
                                 @AuthenticationPrincipal Jwt jwt) {
        return CouponResponse.from(service.update(ownerId(jwt), id, request.cabinId(), request.code(),
                request.type(), request.value(), request.validFrom(), request.validTo(), request.maxUses(),
                request.isActive()));
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
