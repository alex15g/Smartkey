package com.smartkey.messaging.web;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PostMapping;
import jakarta.servlet.http.HttpServletRequest;

import com.smartkey.messaging.service.GuestReservationLinkService;
import com.smartkey.security.ratelimit.ClientAddressResolver;
import com.smartkey.security.ratelimit.RateLimitProperties;
import com.smartkey.security.ratelimit.RateLimitService;

@RestController
@RequestMapping("/api/public/reservations")
public class GuestReservationController {

    private final GuestReservationLinkService links;
    private final RateLimitService rateLimits;
    private final RateLimitProperties rateLimitProperties;
    private final ClientAddressResolver clientAddresses;

    public GuestReservationController(GuestReservationLinkService links, RateLimitService rateLimits,
                                     RateLimitProperties rateLimitProperties,
                                     ClientAddressResolver clientAddresses) {
        this.links = links;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
        this.clientAddresses = clientAddresses;
    }

    @GetMapping("/{token}")
    public ResponseEntity<GuestReservationResponse> get(@PathVariable String token,
                                                        HttpServletRequest request) {
        rateLimits.check("guest-link-get-ip", clientAddresses.resolve(request),
                rateLimitProperties.guestLinkGetPerIp(), rateLimitProperties.window());
        var reservation = links.find(token);
        if (reservation == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Referrer-Policy",
                "no-referrer").body(GuestReservationResponse.from(reservation));
    }

    @PostMapping("/{token}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable String token, HttpServletRequest request) {
        rateLimits.check("guest-link-cancel-ip", clientAddresses.resolve(request),
                rateLimitProperties.guestLinkCancelPerIp(), rateLimitProperties.window());
        links.cancel(token);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer").build();
    }
}
