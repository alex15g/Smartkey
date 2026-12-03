package com.smartkey.messaging.service;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.access.service.AccessCodesIssuedEvent;
import com.smartkey.access.service.IssuedCode;
import com.smartkey.messaging.config.MessagingProperties;
import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.domain.EncryptedPayload;
import com.smartkey.messaging.domain.GuestMessageRecord;
import com.smartkey.messaging.domain.GuestMessageRepository;
import com.smartkey.messaging.domain.MessageStatus;
import com.smartkey.messaging.domain.MessageType;
import com.smartkey.messaging.domain.PaymentReminderCandidate;
import com.smartkey.messaging.domain.ReservationMessageData;
import com.smartkey.reservation.service.ReservationCancelledEvent;
import com.smartkey.reservation.service.ReservationExtendedEvent;
import com.smartkey.reservation.service.ReservationNoShowEvent;
import com.smartkey.reservation.service.ReservationPriceChangedEvent;
import com.smartkey.reservation.service.ReservationCheckedInEvent;
import com.smartkey.reservation.service.ReservationCheckedOutEvent;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationConfirmedEvent;
import com.smartkey.reservation.service.ReservationCreatedEvent;
import com.smartkey.reservation.service.ReservationUpdatedEvent;
import com.smartkey.reservation.service.StayTimeDecidedEvent;
import com.smartkey.reservation.domain.StayTimeKind;

@Service
public class GuestMessageService {

    private static final Logger log = LoggerFactory.getLogger(GuestMessageService.class);
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z");
    private static final Set<String> CHANGE_NOTIFIED_STATUSES = Set.of("PENDING", "CONFIRMED", "CHECKED_IN");

    private final GuestMessageRepository messages;
    private final MessageTemplateService templates;
    private final MessageTemplateRenderer renderer;
    private final MessagePayloadCipher cipher;
    private final MessagingProperties properties;
    private final GuestReservationLinkService links;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public GuestMessageService(GuestMessageRepository messages, MessageTemplateService templates,
                               MessageTemplateRenderer renderer, MessagePayloadCipher cipher,
                               MessagingProperties properties, GuestReservationLinkService links,
                               ObjectMapper mapper, Clock clock, ApplicationEventPublisher events) {
        this.events = events;
        this.messages = messages;
        this.templates = templates;
        this.renderer = renderer;
        this.cipher = cipher;
        this.properties = properties;
        this.links = links;
        this.mapper = mapper;
        this.clock = clock;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onCreated(ReservationCreatedEvent event) {
        if (event.status() != ReservationStatus.PENDING) return;
        ReservationMessageData data = messages.reservationData(event.reservationId()).orElse(null);
        if (data == null || !"PENDING".equals(data.status())) return;
        createMessage(data, MessageType.D2A_REQUEST_RECEIVED, clock.instant(), 0, null, null);
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onConfirmed(ReservationConfirmedEvent event) {
        //the confirmation replaces a request-received email that was not sent yet
        messages.cancelUnsent(event.reservationId(), MessageType.D2A_REQUEST_RECEIVED, clock.instant());
        schedule(event.reservationId(), true, 0);
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onAccessCodesIssued(AccessCodesIssuedEvent event) {
        ReservationMessageData data = messages.reservationData(event.reservationId()).orElse(null);
        if (data == null) return;
        if ("CONFIRMED".equals(data.status()) && event.arrivalCode() != null) {
            sendBothCodes(event, data);
        } else if (("CHECKED_IN".equals(data.status()) || "OVERDUE".equals(data.status()))
                && event.arrivalCode() == null && event.departureCode() != null) {
            sendDeparturePin(event, data);
        }
    }

    private void sendBothCodes(AccessCodesIssuedEvent event, ReservationMessageData data) {
        MessageType type = MessageType.D4_ACCESS_CODES;
        Instant scheduledAt = messages.findLatestForReservationAndType(data.reservationId(), type)
                .map(row -> row.scheduledAt()).orElseGet(() -> scheduledAt(type, data));
        messages.cancelUnsent(data.reservationId(), type, clock.instant());
        int revision = messages.nextRevision(data.reservationId(), type);
        boolean inserted = insertIssuedCodes(data, type, revision, scheduledAt, linkExpiresAt(data),
                event.arrivalCode(), event.departureCode(), Map.of());
        if (inserted) rearmDepartureReminderAfterCodeReissue(data);
    }

    //after check-in the arrival pin is useless, so the guest gets only the new departure pin and its window
    private void sendDeparturePin(AccessCodesIssuedEvent event, ReservationMessageData data) {
        MessageType type = MessageType.D4A_DEPARTURE_PIN;
        Instant now = clock.instant();
        messages.cancelUnsent(data.reservationId(), type, now);
        int revision = messages.nextRevision(data.reservationId(), type);
        Instant expiresAt = earlier(linkExpiresAt(data), event.windows().departureUntil());
        insertIssuedCodes(data, type, revision, now, expiresAt, null, event.departureCode(),
                Map.of("departureFrom", format(event.windows().departureFrom(), data),
                        "departureUntil", format(event.windows().departureUntil(), data)));
    }

    //returns false when the message was stored as failed
    private boolean insertIssuedCodes(ReservationMessageData data, MessageType type, int revision,
                                      Instant scheduledAt, Instant expiresAt, String arrivalCode,
                                      String departureCode, Map<String, String> extraValues) {
        UUID id = UUID.randomUUID();
        try {
            EncryptedPayload encrypted = encryptEmail(id, type, data, arrivalCode, departureCode, expiresAt,
                    extraValues);
            messages.insert(id, data.reservationId(), data.ownerId(), type, data.guestEmail(), revision,
                    stateFor(scheduledAt), scheduledAt, clock.instant(), expiresAt, true,
                    encrypted.keyId(), encrypted.nonce(), encrypted.ciphertext(), null);
            return true;
        } catch (MessagePayloadException ex) {
            insertFailed(id, data, type, revision, scheduledAt, expiresAt, ex.category());
            log.warn("guest access message could not be encrypted for reservation {}: {}", data.reservationId(),
                    ex.category());
        } catch (IllegalArgumentException ex) {
            insertFailed(id, data, type, revision, scheduledAt, expiresAt, "TEMPLATE_INVALID");
            log.warn("guest access message template is invalid for reservation {}", data.reservationId());
        }
        return false;
    }

    @EventListener
    @Order(10)
    @Transactional(propagation = Propagation.MANDATORY)
    public void onCancelled(ReservationCancelledEvent event) {
        messages.cancelAllUnsent(event.reservationId());
        links.revoke(event.reservationId());
        //a rejected request gets no cancellation email
        ReservationMessageData data = messages.reservationData(event.reservationId()).orElse(null);
        if (data != null && "CANCELLED".equals(data.status())) {
            createMessage(data, MessageType.D7_CANCELLATION, clock.instant(), 0, null, null, Map.of());
        }
    }

    //the guest keeps the same link and pins, gets the new departure reminder and one change email with the new check-out
    @EventListener
    @Order(10)
    @Transactional(propagation = Propagation.MANDATORY)
    public void onExtended(ReservationExtendedEvent event) {
        links.extendExpiry(event.reservationId());
        ReservationMessageData data = messages.reservationData(event.reservationId()).orElse(null);
        if (data == null) return;
        //the reminder text names the check-out, so a waiting one is replaced and a sent one is repeated
        messages.cancelUnsent(event.reservationId(), MessageType.D5_DEPARTURE_REMINDER, clock.instant());
        createDepartureReminder(data);
        sendChangedMessage(event.reservationId());
    }

    //a no-show gets no email: the waiting messages are stopped and the guest link is closed
    @EventListener
    @Order(10)
    @Transactional(propagation = Propagation.MANDATORY)
    public void onNoShow(ReservationNoShowEvent event) {
        messages.cancelAllUnsent(event.reservationId());
        links.revoke(event.reservationId());
    }

    @EventListener
    @Order(10)
    @Transactional(propagation = Propagation.MANDATORY)
    public void onCheckedIn(ReservationCheckedInEvent event) {
        messages.cancelUnsent(event.reservationId(), MessageType.D4_ACCESS_CODES, clock.instant());
    }

    @EventListener
    @Order(10)
    @Transactional(propagation = Propagation.MANDATORY)
    public void onCheckedOut(ReservationCheckedOutEvent event) {
        for (MessageType type : new MessageType[]{MessageType.D2_CONFIRMATION, MessageType.D3_ARRIVAL_INSTRUCTIONS,
                MessageType.D4_ACCESS_CODES, MessageType.D4A_DEPARTURE_PIN, MessageType.D5_DEPARTURE_REMINDER}) {
            messages.cancelUnsent(event.reservationId(), type, clock.instant());
        }
        if (messages.findLatestForReservationAndType(event.reservationId(), MessageType.D6_POST_STAY_REVIEW)
                .isEmpty()) {
            ReservationMessageData data = messages.reservationData(event.reservationId()).orElse(null);
            if (data != null && "CHECKED_OUT".equals(data.status())) {
                createMessage(data, MessageType.D6_POST_STAY_REVIEW,
                        clock.instant().plus(properties.getPostCheckoutDelay()), 0, null, null);
            }
        }
    }

    @EventListener
    @Order(10)
    @Transactional(propagation = Propagation.MANDATORY)
    public void onUpdated(ReservationUpdatedEvent event) {
        //the waiting messages carry the current link, so the link is replaced only together with them
        if (event.accessChanged()) {
            links.revoke(event.reservationId());
            rescheduleAfterReservationChange(event.reservationId(), event.revision());
        }
        //a new email address also gets the change email, so it receives the new link even for a pending request
        if (event.stayChanged() || event.accessChanged()) sendChangedMessage(event.reservationId());
    }

    @EventListener
    @Order(10)
    @Transactional(propagation = Propagation.MANDATORY)
    public void onPriceChanged(ReservationPriceChangedEvent event) {
        sendChangedMessage(event.reservationId());
    }

    @EventListener
    @Order(10)
    @Transactional(propagation = Propagation.MANDATORY)
    public void onStayTimeDecided(StayTimeDecidedEvent event) {
        ReservationMessageData data = messages.reservationData(event.reservationId()).orElse(null);
        if (data == null) return;
        if (event.approved()) rescheduleAfterStayTimeChange(event, data);
        MessageType type = MessageType.D7_STAY_TIME_DECISION;
        boolean early = event.kind() == StayTimeKind.EARLY_CHECK_IN;
        createMessage(data, type, clock.instant(), messages.nextRevision(event.reservationId(), type), null, null,
                Map.of("requestKind", early ? "early check-in" : "late check-out",
                        "requestedTime", format(event.requestedAt(), data),
                        "decision", event.approved() ? "approved" : "declined"));
    }

    //an early arrival gets the pins at the latest when the window opens, a late check-out moves the reminder
    private void rescheduleAfterStayTimeChange(StayTimeDecidedEvent event, ReservationMessageData data) {
        if (event.kind() == StayTimeKind.EARLY_CHECK_IN) {
            messages.findLatestForReservationAndType(event.reservationId(), MessageType.D4_ACCESS_CODES)
                    .ifPresent(row -> moveUnsent(row, earlier(row.scheduledAt(), event.requestedAt())));
        } else if (messages.cancelUnsent(event.reservationId(), MessageType.D5_DEPARTURE_REMINDER,
                clock.instant()) > 0) {
            //the reminder text names the check-out, so a waiting reminder is replaced, not only moved in time
            createDepartureReminder(data);
        }
    }

    private void createDepartureReminder(ReservationMessageData data) {
        MessageType type = MessageType.D5_DEPARTURE_REMINDER;
        createMessage(data, type, scheduledAt(type, data), messages.nextRevision(data.reservationId(), type),
                null, null);
    }

    private void moveUnsent(GuestMessageRecord row, Instant target) {
        Instant at = target.isBefore(clock.instant()) ? clock.instant() : target;
        messages.rescheduleUnsent(row.id(), at, stateFor(at));
    }

    //a newer change replaces a change email that was not sent yet
    private void sendChangedMessage(UUID reservationId) {
        ReservationMessageData data = messages.reservationData(reservationId).orElse(null);
        if (data == null || !CHANGE_NOTIFIED_STATUSES.contains(data.status())) return;
        MessageType type = MessageType.D7_RESERVATION_CHANGED;
        messages.cancelUnsent(reservationId, type, clock.instant());
        createMessage(data, type, clock.instant(), messages.nextRevision(reservationId, type), null, null,
                Map.of("totalPrice", messages.totalPriceText(reservationId)));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void createPaymentReminder(PaymentReminderCandidate candidate) {
        createMessage(candidate.data(), MessageType.D7_PAYMENT_REMINDER, clock.instant(), candidate.revision(),
                null, null, Map.of("totalPrice", candidate.totalPrice(), "amountDue", candidate.amountDue(),
                        "dueDate", formatDate(candidate.dueAt(), candidate.data())));
    }

    private void rearmDepartureReminderAfterCodeReissue(ReservationMessageData data) {
        var latest = messages.findLatestForReservationAndType(data.reservationId(),
                MessageType.D5_DEPARTURE_REMINDER);
        if (latest.isPresent() && latest.get().status() == MessageStatus.FAILED
                && ("D4_NOT_DELIVERED".equals(latest.get().lastError())
                || "D4_UNAVAILABLE".equals(latest.get().lastError()))) {
            createMessage(data, MessageType.D5_DEPARTURE_REMINDER,
                    scheduledAt(MessageType.D5_DEPARTURE_REMINDER, data),
                    messages.nextRevision(data.reservationId(), MessageType.D5_DEPARTURE_REMINDER), null, null);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void schedule(UUID reservationId, boolean includeConfirmation, int revision) {
        ReservationMessageData data = messages.reservationData(reservationId).orElse(null);
        if (data == null || !"CONFIRMED".equals(data.status())) {
            return;
        }
        if (includeConfirmation) {
            createMessage(data, MessageType.D2_CONFIRMATION, clock.instant(), revision, null, null);
        }
        createMessage(data, MessageType.D3_ARRIVAL_INSTRUCTIONS,
                scheduledAt(MessageType.D3_ARRIVAL_INSTRUCTIONS, data), revision, null, null);
        createScheduledD4(data, scheduledAt(MessageType.D4_ACCESS_CODES, data), revision);
        if (clock.instant().isBefore(data.checkOut())) {
            createMessage(data, MessageType.D5_DEPARTURE_REMINDER,
                    scheduledAt(MessageType.D5_DEPARTURE_REMINDER, data), revision, null, null);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void rescheduleAfterReservationChange(UUID reservationId, int revision) {
        for (MessageType type : MessageType.values()) {
            if (supersededByChange(type)) messages.cancelUnsent(reservationId, type, clock.instant());
        }
        int nextRevision = revision;
        for (MessageType type : MessageType.values()) {
            if (supersededByChange(type)) nextRevision = Math.max(nextRevision, messages.nextRevision(reservationId, type));
        }
        //the change email replaces the confirmation, so it is not sent again
        schedule(reservationId, false, nextRevision);
    }

    //reminders, cancellations and a reissued departure pin are not tied to the stay dates and keep their revision slot
    private static boolean supersededByChange(MessageType type) {
        return type != MessageType.D7_CANCELLATION && type != MessageType.D7_PAYMENT_REMINDER
                && type != MessageType.D4A_DEPARTURE_PIN;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void prepareD4(UUID messageId, IssuedCode issued) {
        var message = messages.findByIdForUpdate(messageId).orElseThrow();
        if (message.status() != MessageStatus.PROCESSING || message.codesPrepared()
                || message.type() != MessageType.D4_ACCESS_CODES) {
            throw new MessageNoLongerProcessableException();
        }
        ReservationMessageData data = messages.reservationData(message.reservationId()).orElseThrow();
        Instant expiresAt = earlier(linkExpiresAt(data), issued.windows().arrivalUntil());
        EncryptedPayload encrypted = encryptEmail(messageId, MessageType.D4_ACCESS_CODES, data,
                issued.arrivalCode(), issued.departureCode(), expiresAt, Map.of());
        messages.storePayload(messageId, true, encrypted.keyId(), encrypted.nonce(), encrypted.ciphertext(), expiresAt);
    }

    private void createMessage(ReservationMessageData data, MessageType type, Instant scheduledAt, int revision,
                               String arrivalCode, String departureCode) {
        createMessage(data, type, scheduledAt, revision, arrivalCode, departureCode, Map.of());
    }

    private void createMessage(ReservationMessageData data, MessageType type, Instant scheduledAt, int revision,
                               String arrivalCode, String departureCode, Map<String, String> extraValues) {
        UUID id = UUID.randomUUID();
        Instant expiresAt = messagePayloadExpiresAt(data, type, scheduledAt);
        try {
            EncryptedPayload encrypted = encryptEmail(id, type, data,
                    arrivalCode, departureCode, expiresAt, extraValues);
            messages.insert(id, data.reservationId(), data.ownerId(), type, data.guestEmail(), revision,
                    stateFor(scheduledAt), scheduledAt, clock.instant(), expiresAt,
                    type != MessageType.D4_ACCESS_CODES, encrypted.keyId(), encrypted.nonce(),
                    encrypted.ciphertext(), null);
        } catch (MessagePayloadException ex) {
            insertFailed(id, data, type, revision, scheduledAt, expiresAt, ex.category());
            log.warn("guest message {} could not be encrypted for reservation {}: {}", type, data.reservationId(),
                    ex.category());
        } catch (IllegalArgumentException ex) {
            insertFailed(id, data, type, revision, scheduledAt, expiresAt, "TEMPLATE_INVALID");
            log.warn("guest message template {} is invalid for reservation {}", type, data.reservationId());
        }
    }

    private void insertFailed(UUID id, ReservationMessageData data, MessageType type, int revision,
                              Instant scheduledAt, Instant expiresAt, String category) {
        boolean inserted = messages.insert(id, data.reservationId(), data.ownerId(), type, data.guestEmail(),
                revision, MessageStatus.FAILED, scheduledAt, clock.instant(), expiresAt, false,
                null, null, null, category);
        if (inserted) publishFailed(id, data.ownerId(), data.reservationId(), type, category);
    }

    //the owner is told once when a message reaches the terminal failed state
    @Transactional(propagation = Propagation.MANDATORY)
    public void publishFailed(UUID messageId, UUID ownerId, UUID reservationId, MessageType type, String category) {
        events.publishEvent(new GuestMessageFailedEvent(messageId, ownerId, reservationId, type, category));
    }

    private void createScheduledD4(ReservationMessageData data, Instant scheduledAt, int revision) {
        Instant expiresAt = linkExpiresAt(data);
        messages.insert(UUID.randomUUID(), data.reservationId(), data.ownerId(), MessageType.D4_ACCESS_CODES,
                data.guestEmail(), revision, stateFor(scheduledAt), scheduledAt, clock.instant(), expiresAt,
                false, null, null, null, null);
    }

    private EncryptedPayload encryptEmail(UUID id, MessageType type, ReservationMessageData data,
                                          String arrivalCode, String departureCode,
                                          Instant expiresAt, Map<String, String> extraValues) {
        DefaultMessageTemplates.TemplateText template = templates.effective(data.ownerId(), type);
        Map<String, String> values = values(data, arrivalCode, departureCode,
                template.subject().contains("{{reservationLink}}") || template.body().contains("{{reservationLink}}"));
        values.putAll(extraValues);
        EmailContent content = renderer.render(type, template.subject(), template.body(), values);
        try {
            return cipher.encrypt(messageContext(id), mapper.writeValueAsString(content), expiresAt);
        } catch (JsonProcessingException ex) {
            throw new MessagePayloadException("MESSAGE_SERIALIZATION_FAILED");
        }
    }

    public EmailContent decryptEmail(com.smartkey.messaging.domain.GuestMessageRecord message) {
        String json = cipher.decrypt(messageContext(message.id()), new EncryptedPayload(message.encryptionKeyId(),
                message.nonce(), message.encryptedPayload()), message.payloadExpiresAt());
        try {
            return mapper.readValue(json, EmailContent.class);
        } catch (JsonProcessingException ex) {
            throw new MessagePayloadException("MESSAGE_PAYLOAD_INVALID");
        }
    }

    public Map<String, String> values(ReservationMessageData data, String arrivalCode, String departureCode) {
        return values(data, arrivalCode, departureCode, true);
    }

    private Map<String, String> values(ReservationMessageData data, String arrivalCode, String departureCode,
                                      boolean includeReservationLink) {
        Map<String, String> values = new HashMap<>();
        values.put("guestName", data.guestName());
        values.put("guestEmail", data.guestEmail());
        values.put("cabinName", data.cabinName());
        values.put("checkIn", format(data.checkIn(), data));
        values.put("checkOut", format(data.checkOut(), data));
        values.put("guestCount", Integer.toString(data.guestCount()));
        values.put("arrivalCode", arrivalCode);
        values.put("departureCode", departureCode);
        values.put("checkInInstructions", properties.getCheckInInstructions() + " " + properties.getKeyBoxInstructions());
        values.put("checkOutInstructions", properties.getCheckOutInstructions());
        if (includeReservationLink) values.put("reservationLink", links.urlFor(data.reservationId()));
        return values;
    }

    public Instant scheduledAt(MessageType type, ReservationMessageData data) {
        Instant due = switch (type) {
            case D2_CONFIRMATION, D2A_REQUEST_RECEIVED, D4A_DEPARTURE_PIN, D7_CANCELLATION,
                 D7_RESERVATION_CHANGED, D7_PAYMENT_REMINDER, D7_STAY_TIME_DECISION -> clock.instant();
            case D3_ARRIVAL_INSTRUCTIONS -> data.checkIn().minus(properties.getInstructionsLead());
            case D4_ACCESS_CODES -> LocalDateTime.of(data.checkIn().atZone(zoneOf(data)).toLocalDate(),
                    properties.getArrivalTime()).atZone(zoneOf(data)).toInstant();
            case D5_DEPARTURE_REMINDER -> data.checkOut().minus(properties.getDepartureLead());
            case D6_POST_STAY_REVIEW -> clock.instant().plus(properties.getPostCheckoutDelay());
        };
        return due.isBefore(clock.instant()) ? clock.instant() : due;
    }

    public Instant linkExpiresAt(ReservationMessageData data) {
        return data.checkOut().plus(properties.getGuestLinkRetention());
    }

    private Instant messagePayloadExpiresAt(ReservationMessageData data, MessageType type, Instant scheduledAt) {
        if (type != MessageType.D6_POST_STAY_REVIEW) return linkExpiresAt(data);
        Instant retentionStartsAt = scheduledAt.isAfter(data.checkOut()) ? scheduledAt : data.checkOut();
        return retentionStartsAt.plus(properties.getGuestLinkRetention());
    }

    public static String messageContext(UUID id) {
        return "guest-message:" + id;
    }

    private String format(Instant value, ReservationMessageData data) {
        return DATE_FORMAT.format(value.atZone(zoneOf(data)));
    }

    private String formatDate(Instant value, ReservationMessageData data) {
        return DateTimeFormatter.ISO_LOCAL_DATE.format(value.atZone(zoneOf(data)));
    }

    //the property time zone wins, the global messaging zone is only a fallback for a missing or broken value
    private ZoneId zoneOf(ReservationMessageData data) {
        if (data.timezone() == null || data.timezone().isBlank()) return properties.zoneId();
        try {
            return ZoneId.of(data.timezone());
        } catch (DateTimeException ex) {
            return properties.zoneId();
        }
    }

    private static Instant earlier(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }

    private MessageStatus stateFor(Instant scheduledAt) {
        return scheduledAt.isAfter(clock.instant()) ? MessageStatus.SCHEDULED : MessageStatus.PENDING;
    }
}
