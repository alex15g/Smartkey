package com.smartkey.owner;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.payment.PaymentsDueService;

//alerts the owner once per reservation, kind and due date when a deposit or balance becomes overdue
@Service
public class OwnerPaymentWatchdog {

    static final String CATEGORY = "PAYMENT_OVERDUE";
    private static final DateTimeFormatter DUE_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final OwnerNotificationRepository notifications;
    private final PaymentsDueService paymentsDue;

    public OwnerPaymentWatchdog(OwnerNotificationRepository notifications, PaymentsDueService paymentsDue) {
        this.notifications = notifications;
        this.paymentsDue = paymentsDue;
    }

    @Transactional
    public int notifyOverduePayments(Instant now) {
        List<PaymentsDueService.OverdueItem> overdue = paymentsDue.overdueForAllOwners(now);
        for (var item : overdue) {
            boolean deposit = "DEPOSIT".equals(item.kind());
            String title = deposit ? "Avans restant" : "Sold restant";
            String amount = item.openAmount() != null && item.openAmount().signum() > 0
                    ? " Suma rămasă: " + item.openAmount().toPlainString() + " " + item.currency() + "." : "";
            String body = (deposit ? "Avansul" : "Soldul") + " rezervării lui " + item.guestName() + " pentru "
                    + item.cabinName() + " a depășit scadența din "
                    + DUE_DATE.format(item.dueAt().atZone(ZoneId.of("UTC"))) + "." + amount
                    + " Înregistrează încasarea sau contactează oaspetele.";
            //a new due date is a new source, so it alerts again
            UUID sourceId = UUID.nameUUIDFromBytes((item.reservationId() + "|" + item.kind() + "|" + item.dueAt())
                    .getBytes(StandardCharsets.UTF_8));
            notifications.insert(item.ownerId(), CATEGORY, title, body, "RESERVATION", item.reservationId(),
                    sourceId, now);
        }
        return overdue.size();
    }
}
