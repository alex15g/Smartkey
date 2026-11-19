package com.smartkey.messaging.domain;

import java.time.Instant;

//revision 0 is the deposit reminder and revision 1 the balance reminder, amounts include the currency
public record PaymentReminderCandidate(ReservationMessageData data, int revision, Instant dueAt,
                                       String amountDue, String totalPrice) {
}
