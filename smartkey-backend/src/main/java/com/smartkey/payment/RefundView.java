package com.smartkey.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RefundView(UUID id, UUID reservationId, BigDecimal amount, String method,
                         Instant refundedAt, String note) {
    public static RefundView from(RefundRecord refund) {
        return new RefundView(refund.getId(), refund.getReservationId(), refund.getAmount(),
                refund.getMethod().name(), refund.getRefundedAt(), refund.getNote());
    }
}
