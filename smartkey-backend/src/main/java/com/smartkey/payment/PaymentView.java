package com.smartkey.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentView(UUID id, UUID reservationId, BigDecimal amount, String method,
                          Instant receivedAt, String note) {
    public static PaymentView from(PaymentRecord payment) {
        return new PaymentView(payment.getId(), payment.getReservationId(), payment.getAmount(),
                payment.getMethod().name(), payment.getReceivedAt(), payment.getNote());
    }
}
