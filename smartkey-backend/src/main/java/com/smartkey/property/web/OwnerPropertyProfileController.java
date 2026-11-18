package com.smartkey.property.web;

import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.property.service.OwnerPropertyProfile;
import com.smartkey.property.service.PropertyProfileService;

@RestController
@RequestMapping("/api/properties/me/public-profile")
public class OwnerPropertyProfileController {

    private final PropertyProfileService profiles;

    public OwnerPropertyProfileController(PropertyProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    public OwnerPropertyProfile get(@AuthenticationPrincipal Jwt jwt) {
        return profiles.ownerProfile(ownerId(jwt));
    }

    @PutMapping
    public OwnerPropertyProfile update(@Valid @RequestBody UpdateOwnerPropertyProfileRequest request,
                                       @AuthenticationPrincipal Jwt jwt) {
        return profiles.update(ownerId(jwt), request);
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
