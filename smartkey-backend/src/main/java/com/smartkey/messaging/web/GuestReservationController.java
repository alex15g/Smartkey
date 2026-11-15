package com.smartkey.messaging.web;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.messaging.service.GuestReservationLinkService;

@RestController
@RequestMapping("/api/public/reservations")
public class GuestReservationController {

    private final GuestReservationLinkService links;

    public GuestReservationController(GuestReservationLinkService links) {
        this.links = links;
    }

    @GetMapping("/{token}")
    public ResponseEntity<GuestReservationResponse> get(@PathVariable String token) {
        var reservation = links.find(token);
        if (reservation == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Referrer-Policy",
                "no-referrer").body(GuestReservationResponse.from(reservation));
    }
}
