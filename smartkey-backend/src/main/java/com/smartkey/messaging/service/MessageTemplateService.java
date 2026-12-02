package com.smartkey.messaging.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.domain.MessageTemplateRecord;
import com.smartkey.messaging.domain.MessageTemplateRepository;
import com.smartkey.messaging.domain.MessageType;
import com.smartkey.messaging.web.MessageTemplatePreviewResponse;
import com.smartkey.messaging.web.MessageTemplateRequest;
import com.smartkey.messaging.web.MessageTemplateResponse;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class MessageTemplateService {

    private static final Map<String, String> SAMPLE_VALUES = Map.ofEntries(
            Map.entry("guestName", "Maria Example"),
            Map.entry("guestEmail", "guest@example.com"),
            Map.entry("cabinName", "Example Cabin"),
            Map.entry("checkIn", "2030-01-10 15:00 UTC"),
            Map.entry("checkOut", "2030-01-12 11:00 UTC"),
            Map.entry("guestCount", "2"),
            Map.entry("arrivalCode", "[sample arrival PIN]"),
            Map.entry("departureCode", "[sample departure PIN]"),
            Map.entry("checkInInstructions", "Sample arrival instructions."),
            Map.entry("checkOutInstructions", "Sample departure instructions."),
            Map.entry("reservationLink", "https://example.com/reservations/sample"),
            Map.entry("totalPrice", "450.00 EUR"),
            Map.entry("amountDue", "150.00 EUR"),
            Map.entry("dueDate", "2030-01-05"),
            Map.entry("requestKind", "late check-out"),
            Map.entry("requestedTime", "2030-01-12 13:00 UTC"),
            Map.entry("decision", "approved"),
            Map.entry("departureFrom", "2030-01-12 10:00 UTC"),
            Map.entry("departureUntil", "2030-01-12 13:00 UTC"));

    private final MessageTemplateRepository templates;
    private final DefaultMessageTemplates defaults;
    private final MessageTemplateRenderer renderer;
    private final Clock clock;
    private final OwnerAuditService audit;

    public MessageTemplateService(MessageTemplateRepository templates, DefaultMessageTemplates defaults,
                                  MessageTemplateRenderer renderer, Clock clock, OwnerAuditService audit) {
        this.templates = templates;
        this.defaults = defaults;
        this.renderer = renderer;
        this.clock = clock;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<MessageTemplateResponse> list(UUID ownerId) {
        List<MessageTemplateResponse> result = new ArrayList<>();
        for (MessageType type : MessageType.values()) {
            var custom = templates.findForOwnerAndType(ownerId, type);
            if (custom.isPresent()) {
                result.add(MessageTemplateResponse.custom(custom.get()));
            } else {
                DefaultMessageTemplates.TemplateText fallback = defaults.get(type);
                result.add(MessageTemplateResponse.defaults(type, fallback.subject(), fallback.body()));
            }
        }
        return result;
    }

    @Transactional
    public MessageTemplateResponse create(UUID ownerId, MessageTemplateRequest request) {
        validate(request);
        if (templates.existsForOwnerAndType(ownerId, request.type())) {
            throw new ConflictException("a template for this message type already exists");
        }
        try {
            UUID id = templates.create(ownerId, request.type(), request.subjectTemplate(), request.bodyTemplate(),
                    clock.instant());
            audit.record(ownerId, "MESSAGE_TEMPLATE_CREATED", "MESSAGE_TEMPLATE", id, "type=" + request.type());
            return MessageTemplateResponse.custom(templates.findOwned(id, ownerId).orElseThrow());
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("a template for this message type already exists");
        }
    }

    @Transactional
    public MessageTemplateResponse update(UUID id, UUID ownerId, MessageTemplateRequest request) {
        MessageTemplateRecord existing = requireOwned(id, ownerId);
        if (existing.type() != request.type()) {
            throw new IllegalArgumentException("template type cannot be changed");
        }
        validate(request);
        templates.update(id, ownerId, request.subjectTemplate(), request.bodyTemplate(), clock.instant());
        audit.record(ownerId, "MESSAGE_TEMPLATE_UPDATED", "MESSAGE_TEMPLATE", id,
                "type=" + request.type() + " content updated");
        return MessageTemplateResponse.custom(requireOwned(id, ownerId));
    }

    @Transactional
    public MessageTemplateResponse setEnabled(UUID id, UUID ownerId, boolean enabled) {
        MessageTemplateRecord existing = requireOwned(id, ownerId);
        templates.setEnabled(id, ownerId, enabled, clock.instant());
        audit.record(ownerId, enabled ? "MESSAGE_TEMPLATE_ENABLED" : "MESSAGE_TEMPLATE_DISABLED",
                "MESSAGE_TEMPLATE", id, "type=" + existing.type());
        return MessageTemplateResponse.custom(requireOwned(id, ownerId));
    }

    //renders with fixed sample values: no reservation, guest link, PIN or email is involved
    public MessageTemplatePreviewResponse preview(MessageTemplateRequest request) {
        EmailContent content = renderer.render(request.type(), request.subjectTemplate(), request.bodyTemplate(),
                SAMPLE_VALUES);
        return new MessageTemplatePreviewResponse(content.subject(), content.htmlBody());
    }

    public DefaultMessageTemplates.TemplateText effective(UUID ownerId, MessageType type) {
        return templates.findForOwnerAndType(ownerId, type)
                .filter(MessageTemplateRecord::enabled)
                .map(template -> new DefaultMessageTemplates.TemplateText(
                        template.subjectTemplate(), template.bodyTemplate()))
                .orElseGet(() -> defaults.get(type));
    }

    private MessageTemplateRecord requireOwned(UUID id, UUID ownerId) {
        return templates.findOwned(id, ownerId).orElseThrow(() -> new NotFoundException("message template not found"));
    }

    private void validate(MessageTemplateRequest request) {
        renderer.validateTemplate(request.type(), request.subjectTemplate(), request.bodyTemplate());
    }
}
