package com.smartkey.payment;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.smartkey.owner.OwnerAuditService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/reservations/{reservationId}/payments")
public class PaymentController {

    private final PaymentService payments;
    private final OwnerAuditService audit;

    public PaymentController(PaymentService payments, OwnerAuditService audit) {
        this.payments = payments;
        this.audit = audit;
    }

    @GetMapping
    public List<PaymentView> list(@PathVariable UUID reservationId, @AuthenticationPrincipal Jwt jwt) {
        return payments.list(ownerId(jwt), reservationId);
    }

    @PostMapping
    public PaymentView record(@PathVariable UUID reservationId, @Valid @RequestBody PaymentRequest request,
                              @AuthenticationPrincipal Jwt jwt) {
        PaymentView payment = payments.record(ownerId(jwt), reservationId, request);
        audit.record(ownerId(jwt), "PAYMENT_RECORDED", "PAYMENT", payment.id(),
                payment.amount() + " " + payment.method());
        return payment;
    }

    private UUID ownerId(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
