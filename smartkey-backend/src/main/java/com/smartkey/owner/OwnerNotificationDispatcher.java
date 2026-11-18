package com.smartkey.owner;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.smtp.EmailSender;
import com.smartkey.messaging.smtp.MailDeliveryException;

@Component
public class OwnerNotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OwnerNotificationDispatcher.class);
    private static final int BATCH_SIZE = 25;
    private static final Duration PROCESSING_LEASE = Duration.ofMinutes(5);
    private static final Duration MAX_RETRY_DELAY = Duration.ofHours(6);

    private final OwnerNotificationRepository notifications;
    private final EmailSender sender;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public OwnerNotificationDispatcher(OwnerNotificationRepository notifications, EmailSender sender, Clock clock,
                                       PlatformTransactionManager transactionManager) {
        this.notifications = notifications;
        this.sender = sender;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(fixedDelayString = "PT10S", initialDelayString = "PT20S")
    public int dispatchDue() {
        if (!sender.isConfigured()) return 0;
        Instant now = clock.instant();
        List<Map<String, Object>> due = transaction.execute(status -> notifications.claimDue(
                now, now.minus(PROCESSING_LEASE), BATCH_SIZE));
        if (due == null) return 0;
        int sent = 0;
        for (Map<String, Object> row : due) {
            if (deliver(row)) sent++;
        }
        return sent;
    }

    private boolean deliver(Map<String, Object> row) {
        var id = (java.util.UUID) row.get("id");
        int attempts = ((Number) row.get("attempts")).intValue();
        try {
            String title = String.valueOf(row.get("title"));
            String body = String.valueOf(row.get("body"));
            EmailContent content = notifications.emailContent(title, body);
            sender.send(id, String.valueOf(row.get("recipient")), content);
            notifications.markSent(id);
            return true;
        } catch (MailDeliveryException ex) {
            fail(id, attempts, ex.category(), ex.transientFailure());
        } catch (RuntimeException ex) {
            fail(id, attempts, "DELIVERY_FAILURE", true);
        }
        return false;
    }

    private void fail(java.util.UUID id, int attempts, String category, boolean transientFailure) {
        boolean retry = transientFailure && attempts < 5;
        notifications.markFailure(id, attempts, category, retry, clock.instant().plus(retryDelay(attempts)));
        log.warn("owner notification {} delivery recorded as {}", id, category);
    }

    private Duration retryDelay(int attempt) {
        long multiplier = 1L << Math.min(Math.max(attempt - 1, 0), 20);
        Duration delay;
        try {
            delay = Duration.ofMinutes(1).multipliedBy(multiplier);
        } catch (ArithmeticException ex) {
            delay = MAX_RETRY_DELAY;
        }
        return delay.compareTo(MAX_RETRY_DELAY) > 0 ? MAX_RETRY_DELAY : delay;
    }
}
