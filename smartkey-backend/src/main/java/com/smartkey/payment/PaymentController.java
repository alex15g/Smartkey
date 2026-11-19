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
@RequestMapping("/api/reservations/{reservationId}/payments")
public class PaymentController {

    private final PaymentService payments;
    private final OwnerAuditService audit;
    private final Clock clock;

    public PaymentController(PaymentService payments, OwnerAuditService audit, Clock clock) {
        this.payments = payments;
        this.audit = audit;
        this.clock = clock;
    }

    @GetMapping
    public List<PaymentView> list(@PathVariable UUID reservationId, @AuthenticationPrincipal Jwt jwt) {
        return payments.list(ownerId(jwt), reservationId);
    }

    @GetMapping("/summary")
    public PaymentSummary summary(@PathVariable UUID reservationId, @AuthenticationPrincipal Jwt jwt) {
        return payments.summary(ownerId(jwt), reservationId);
    }

    @PostMapping
    public PaymentView record(@PathVariable UUID reservationId, @Valid @RequestBody PaymentRequest request,
                              @AuthenticationPrincipal Jwt jwt) {
        PaymentView payment = payments.record(ownerId(jwt), reservationId, request);
        audit.record(ownerId(jwt), "PAYMENT_RECORDED", "PAYMENT", payment.id(),
                payment.amount() + " " + payment.method());
        return payment;
    }

    @PutMapping("/terms")
    public ReservationResponse updateTerms(@PathVariable UUID reservationId,
                                           @Valid @RequestBody PaymentTermsRequest request,
                                           @AuthenticationPrincipal Jwt jwt) {
        Reservation reservation = payments.updateTerms(ownerId(jwt), reservationId, request);
        audit.record(ownerId(jwt), "PAYMENT_TERMS_UPDATED", "RESERVATION", reservationId,
                "deposit=" + reservation.getDepositAmount() + "; depositDue=" + reservation.getDepositDueAt()
                        + "; balanceDue=" + reservation.getBalanceDueAt());
        return ReservationResponse.from(reservation, clock.instant());
    }

    //the price change is audited inside the service, together with the old and new price
    @PutMapping("/price")
    public ReservationResponse changePrice(@PathVariable UUID reservationId,
                                           @Valid @RequestBody ReservationPriceRequest request,
                                           @AuthenticationPrincipal Jwt jwt) {
        Reservation reservation = payments.changePrice(ownerId(jwt), reservationId, request);
        return ReservationResponse.from(reservation, clock.instant());
    }

    private UUID ownerId(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
