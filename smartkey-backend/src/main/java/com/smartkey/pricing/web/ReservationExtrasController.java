package com.smartkey.pricing.web;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.pricing.domain.ExtraMode;
import com.smartkey.pricing.domain.ReservationExtraRepository;
import com.smartkey.reservation.service.ReservationGateway;

//the extras a guest bought with a reservation, as they were when the guest booked
@RestController
@RequestMapping("/api/reservations/{reservationId}/extras")
public class ReservationExtrasController {

    public record Line(String name, ExtraMode mode, BigDecimal unitPrice, int units, BigDecimal lineTotal) {
    }

    private final ReservationExtraRepository extras;
    private final ReservationGateway reservations;

    public ReservationExtrasController(ReservationExtraRepository extras, ReservationGateway reservations) {
        this.extras = extras;
        this.reservations = reservations;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<Line> list(@PathVariable UUID reservationId, @AuthenticationPrincipal Jwt jwt) {
        //a reservation of another owner is not found
        reservations.cabinIdForOwner(reservationId, UUID.fromString(jwt.getSubject()));
        return extras.findByReservationIdOrderByNameAscIdAsc(reservationId).stream()
                .map(extra -> extra.toLine())
                .map(line -> new Line(line.name(), line.mode(), line.unitPrice(), line.units(), line.lineTotal()))
                .toList();
    }
}
