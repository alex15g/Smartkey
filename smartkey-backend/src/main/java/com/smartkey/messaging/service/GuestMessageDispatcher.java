package com.smartkey.messaging.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.access.service.AccessCodeService;
import com.smartkey.access.service.IssuedCode;
import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.messaging.config.MessagingProperties;
import com.smartkey.messaging.domain.GuestMessageRecord;
import com.smartkey.messaging.domain.GuestMessageRepository;
import com.smartkey.messaging.domain.MessageStatus;
import com.smartkey.messaging.domain.MessageType;
import com.smartkey.messaging.smtp.EmailSender;
import com.smartkey.messaging.smtp.MailDeliveryException;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationGateway;
import com.smartkey.reservation.service.ReservationView;

@Service
public class GuestMessageDispatcher {

    private static final Logger log = LoggerFactory.getLogger(GuestMessageDispatcher.class);
    private static final int BATCH_SIZE = 25;
    private static final Duration MAX_RETRY_DELAY = Duration.ofHours(6);

    private final GuestMessageRepository messages;
    private final GuestMessageService messageService;
    private final EmailSender sender;
    private final AccessCodeService accessCodes;
    private final ReservationGateway reservations;
    private final CabinGateway cabins;
    private final MessagingProperties properties;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public GuestMessageDispatcher(GuestMessageRepository messages, GuestMessageService messageService,
                                  EmailSender sender, AccessCodeService accessCodes,
                                  ReservationGateway reservations, CabinGateway cabins,
                                  MessagingProperties properties, Clock clock,
                                  PlatformTransactionManager transactionManager) {
        this.messages = messages;
        this.messageService = messageService;
        this.sender = sender;
        this.accessCodes = accessCodes;
        this.reservations = reservations;
        this.cabins = cabins;
        this.properties = properties;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public int dispatchDue() {
        List<UUID> due = claimDue();
        int accepted = 0;
        for (UUID id : due) {
            if (dispatchOne(id)) accepted++;
        }
        return accepted;
    }

    public int clearExpiredLinks() {
        return transaction.execute(status -> messages.clearExpiredGuestLinks(clock.instant()));
    }

    private List<UUID> claimDue() {
        return transaction.execute(status -> {
            Instant now = clock.instant();
            Instant leaseBefore = now.minus(properties.getProcessingLease());
            messages.failExpiredOrExhausted(now, leaseBefore, properties.getMaxAttempts()).forEach(failed ->
                    messageService.publishFailed(failed.id(), failed.ownerId(), failed.reservationId(),
                            failed.type(), failed.errorCategory()));
            List<UUID> ids = messages.lockDue(now, leaseBefore, properties.getMaxAttempts(), BATCH_SIZE);
            ids.forEach(id -> messages.claim(id, now));
            return ids;
        });
    }

    private boolean dispatchOne(UUID id) {
        Optional<GuestMessageRecord> optional = messages.findById(id);
        if (optional.isEmpty() || optional.get().status() != MessageStatus.PROCESSING) return false;
        GuestMessageRecord message = optional.get();
        if (message.type() == MessageType.D5_DEPARTURE_REMINDER) {
            Optional<GuestMessageRecord> d4 = messages.findLatestForReservationAndType(
                    message.reservationId(), MessageType.D4_ACCESS_CODES);
            if (d4.isEmpty()) {
                messages.failBeforeDelivery(id, "D4_UNAVAILABLE");
                return false;
            }
            if (d4.get().status() == MessageStatus.FAILED || d4.get().status() == MessageStatus.CANCELLED) {
                messages.failBeforeDelivery(id, "D4_NOT_DELIVERED");
                return false;
            }
            if (d4.get().status() != MessageStatus.SENT) {
                messages.deferUntil(id, clock.instant().plus(properties.getRetryBase()));
                return false;
            }
        }
        if (!sender.isConfigured()) {
            return fail(id, "SMTP_NOT_CONFIGURED");
        }
        if (message.type() == MessageType.D4_ACCESS_CODES && !message.codesPrepared()) {
            try {
                if (!prepareD4(id, message.reservationId())) return false;
            } catch (MessageNoLongerProcessableException ex) {
                return false;
            } catch (RuntimeException ex) {
                return fail(id, failureCategory(ex));
            }
        }
        return sendAndRecord(id);
    }

    private boolean prepareD4(UUID messageId, UUID reservationId) {
        return transaction.execute(status -> {
            GuestMessageRecord initial = messages.findById(messageId).orElse(null);
            if (initial == null || initial.status() != MessageStatus.PROCESSING) return false;
            UUID cabinId = reservations.cabinId(reservationId);
            cabins.lockActive(cabinId);
            ReservationView reservation = reservations.viewForMessagingForUpdate(reservationId);
            if (reservation.status() != ReservationStatus.CONFIRMED) {
                messages.cancelById(messageId, "RESERVATION_NOT_CONFIRMED");
                return false;
            }
            if (initial.codesPrepared()) return true;
            IssuedCode codes = accessCodes.issueForGuestDelivery(reservationId);
            messageService.prepareD4(messageId, codes);
            return true;
        });
    }

    private boolean sendAndRecord(UUID id) {
        Boolean accepted = transaction.execute(status -> {
            GuestMessageRecord message = messages.findByIdForUpdate(id).orElse(null);
            if (message == null || message.status() != MessageStatus.PROCESSING) return false;
            try {
                sender.send(message.id(), message.recipientEmail(), messageService.decryptEmail(message));
                messages.markSent(id, clock.instant());
                return true;
            } catch (MailDeliveryException ex) {
                recordFailure(message, ex.category(), ex.transientFailure());
                return false;
            } catch (MessagePayloadException ex) {
                recordFailure(message, ex.category(), false);
                return false;
            } catch (RuntimeException ex) {
                recordFailure(message, "DELIVERY_FAILURE", true);
                log.warn("guest message delivery failed for {}", id);
                return false;
            }
        });
        return Boolean.TRUE.equals(accepted);
    }

    private boolean fail(UUID id, String category) {
        transaction.executeWithoutResult(status -> {
            GuestMessageRecord message = messages.findByIdForUpdate(id).orElse(null);
            if (message != null && message.status() == MessageStatus.PROCESSING) {
                recordFailure(message, category, false);
            }
        });
        return false;
    }

    private void recordFailure(GuestMessageRecord message, String category, boolean transientFailure) {
        boolean retry = transientFailure && message.attempts() < properties.getMaxAttempts()
                && (message.payloadExpiresAt() == null || message.payloadExpiresAt().isAfter(clock.instant()));
        messages.markFailure(message.id(), clock.instant(), category, retry,
                retryAt(message.attempts()));
        if (!retry) {
            messageService.publishFailed(message.id(), message.ownerId(), message.reservationId(),
                    message.type(), category);
        }
        log.warn("guest message {} processing recorded as {}", message.id(), category);
    }

    Instant retryAt(int attempt) {
        long factor = 1L << Math.min(Math.max(attempt - 1, 0), 20);
        Duration delay;
        try {
            delay = properties.getRetryBase().multipliedBy(factor);
        } catch (ArithmeticException ex) {
            delay = MAX_RETRY_DELAY;
        }
        if (delay.compareTo(MAX_RETRY_DELAY) > 0) delay = MAX_RETRY_DELAY;
        return clock.instant().plus(delay);
    }

    private String failureCategory(RuntimeException ex) {
        if (ex instanceof MessagePayloadException payload) return payload.category();
        if (ex instanceof MailDeliveryException mail) return mail.category();
        if (ex instanceof IllegalStateException) return "ACCESS_WINDOW_UNAVAILABLE";
        return "MESSAGE_PREPARATION_FAILURE";
    }
}
