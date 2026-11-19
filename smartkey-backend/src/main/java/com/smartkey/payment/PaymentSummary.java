package com.smartkey.payment;

import java.math.BigDecimal;

//money position of one reservation, the suggested refund is informational only
public record PaymentSummary(BigDecimal totalPrice, String currency, BigDecimal depositAmount, BigDecimal paidTotal,
                             BigDecimal refundedTotal, BigDecimal netPaid, BigDecimal balanceDue,
                             BigDecimal cancellationPenaltyAmount, String cancellationPenaltyNote,
                             BigDecimal suggestedRefund) {
}
