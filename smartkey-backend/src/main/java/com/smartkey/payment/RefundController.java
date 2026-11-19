package com.smartkey.payment;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.owner.OwnerAuditService;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.web.ReservationResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/reservations/{reservationId}")
public class RefundController {

    private final PaymentService payments;
    private final OwnerAuditService audit;
    private final Clock clock;

    public RefundController(PaymentService payments, OwnerAuditService audit, Clock clock) {
        this.payments = payments;
        this.audit = audit;
        this.clock = clock;
    }

    @GetMapping("/refunds")
    public List<RefundView> list(@PathVariable UUID reservationId, @AuthenticationPrincipal Jwt jwt) {
        return payments.listRefunds(ownerId(jwt), reservationId);
    }

    @PostMapping("/refunds")
    public RefundView refund(@PathVariable UUID reservationId, @Valid @RequestBody RefundRequest request,
                             @AuthenticationPrincipal Jwt jwt) {
        RefundView refund = payments.refund(ownerId(jwt), reservationId, request);
        audit.record(ownerId(jwt), "PAYMENT_REFUNDED", "PAYMENT", refund.id(),
                refund.amount() + " " + refund.method());
        return refund;
    }

    @PutMapping("/cancellation-penalty")
    public ReservationResponse setPenalty(@PathVariable UUID reservationId,
                                          @Valid @RequestBody CancellationPenaltyRequest request,
                                          @AuthenticationPrincipal Jwt jwt) {
        Reservation reservation = payments.setCancellationPenalty(ownerId(jwt), reservationId, request);
        audit.record(ownerId(jwt), "CANCELLATION_PENALTY_SET", "RESERVATION", reservationId,
                "penalty=" + (reservation.getCancellationPenaltyAmount() == null
                        ? "none" : reservation.getCancellationPenaltyAmount().toPlainString()));
        return ReservationResponse.from(reservation, clock.instant());
    }

    private UUID ownerId(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
