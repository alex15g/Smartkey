package com.smartkey.messaging.web;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.messaging.domain.MessageTemplateRecord;
import com.smartkey.messaging.domain.MessageType;

public record MessageTemplateResponse(UUID id, MessageType type, String subjectTemplate, String bodyTemplate,
                                     boolean enabled, boolean customizable, Instant updatedAt) {
    public static MessageTemplateResponse custom(MessageTemplateRecord template) {
        return new MessageTemplateResponse(template.id(), template.type(), template.subjectTemplate(),
                template.bodyTemplate(), template.enabled(), true, template.updatedAt());
    }

    public static MessageTemplateResponse defaults(MessageType type, String subject, String body) {
        return new MessageTemplateResponse(null, type, subject, body, true, false, null);
    }
}
