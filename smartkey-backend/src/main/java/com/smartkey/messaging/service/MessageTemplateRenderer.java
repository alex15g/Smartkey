package com.smartkey.messaging.service;

import java.util.Map;
import java.util.Set;
import java.util.ArrayDeque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.domain.MessageType;

@Component
public class MessageTemplateRenderer {

    private static final Pattern VARIABLE = Pattern.compile("\\{\\{([A-Za-z][A-Za-z0-9]*)\\}\\}");
    private static final Pattern HTML_TAG = Pattern.compile("<(/?)([A-Za-z]+)([^>]*)>");
    private static final Set<String> VARIABLES = Set.of("guestName", "guestEmail", "cabinName", "checkIn",
            "checkOut", "guestCount", "arrivalCode", "departureCode",
            "checkInInstructions", "checkOutInstructions", "reservationLink");
    //payment variables are valid only for the message types that always have a value for them
    private static final Map<String, Set<MessageType>> TYPED_VARIABLES = Map.of(
            "totalPrice", Set.of(MessageType.D7_RESERVATION_CHANGED, MessageType.D7_PAYMENT_REMINDER),
            "amountDue", Set.of(MessageType.D7_PAYMENT_REMINDER),
            "dueDate", Set.of(MessageType.D7_PAYMENT_REMINDER),
            "requestKind", Set.of(MessageType.D7_STAY_TIME_DECISION),
            "requestedTime", Set.of(MessageType.D7_STAY_TIME_DECISION),
            "decision", Set.of(MessageType.D7_STAY_TIME_DECISION),
            "departureFrom", Set.of(MessageType.D4A_DEPARTURE_PIN),
            "departureUntil", Set.of(MessageType.D4A_DEPARTURE_PIN));
    private static final Set<String> SAFE_TAGS = Set.of("p", "br", "strong", "b", "em", "i", "ul", "ol", "li", "a");

    public EmailContent render(MessageType type, String subjectTemplate, String bodyTemplate,
                               Map<String, String> values) {
        validateTemplate(type, subjectTemplate, bodyTemplate);
        return new EmailContent(renderText(subjectTemplate, values), renderHtml(bodyTemplate, values));
    }

    public void validateTemplate(MessageType type, String subjectTemplate, String bodyTemplate) {
        if (subjectTemplate == null || subjectTemplate.isBlank() || subjectTemplate.length() > 255
                || subjectTemplate.contains("\r") || subjectTemplate.contains("\n")) {
            throw new IllegalArgumentException("subject template is invalid");
        }
        if (bodyTemplate == null || bodyTemplate.isBlank() || bodyTemplate.length() > 20_000) {
            throw new IllegalArgumentException("body template is invalid");
        }
        validateVariables(type, subjectTemplate);
        validateVariables(type, bodyTemplate);
        validateHtml(bodyTemplate);
        if (type == MessageType.D3_ARRIVAL_INSTRUCTIONS
                && !bodyTemplate.contains("{{checkInInstructions}}")) {
            throw new IllegalArgumentException("D3 template must include arrival instructions");
        }
        if (type == MessageType.D4_ACCESS_CODES
                && (!bodyTemplate.contains("{{arrivalCode}}") || !bodyTemplate.contains("{{departureCode}}")
                || !bodyTemplate.contains("{{checkInInstructions}}"))) {
            throw new IllegalArgumentException("D4 template must include both access codes and arrival instructions");
        }
        if (type == MessageType.D4A_DEPARTURE_PIN && !bodyTemplate.contains("{{departureCode}}")) {
            throw new IllegalArgumentException("D4A template must include the departure code");
        }
        if (type == MessageType.D5_DEPARTURE_REMINDER && !bodyTemplate.contains("{{checkOutInstructions}}")) {
            throw new IllegalArgumentException("D5 template must include checkout instructions");
        }
    }

    private void validateHtml(String template) {
        Matcher matcher = HTML_TAG.matcher(template);
        StringBuilder textOnly = new StringBuilder();
        ArrayDeque<String> openTags = new ArrayDeque<>();
        int offset = 0;
        while (matcher.find()) {
            textOnly.append(template, offset, matcher.start());
            String tag = matcher.group(2).toLowerCase(java.util.Locale.ROOT);
            String attributes = matcher.group(3).trim();
            boolean closing = !matcher.group(1).isEmpty();
            if (!SAFE_TAGS.contains(tag)) {
                throw new IllegalArgumentException("unsupported HTML element in template");
            }
            if (tag.equals("a")) {
                if (closing) {
                    if (!attributes.isEmpty()) throw new IllegalArgumentException("HTML attributes are not allowed");
                } else if (!attributes.equals("href=\"{{reservationLink}}\"")) {
                    throw new IllegalArgumentException("only the reservation link is allowed on anchors");
                }
            } else if (!attributes.isEmpty()) {
                throw new IllegalArgumentException("HTML attributes are not allowed in message templates");
            }
            if (closing) {
                if (openTags.isEmpty() || !openTags.pop().equals(tag)) {
                    throw new IllegalArgumentException("unbalanced HTML in message template");
                }
            } else if (!tag.equals("br")) {
                openTags.push(tag);
            }
            offset = matcher.end();
        }
        textOnly.append(template.substring(offset));
        if (textOnly.indexOf("<") >= 0 || textOnly.indexOf(">") >= 0) {
            throw new IllegalArgumentException("malformed HTML in message template");
        }
        if (!openTags.isEmpty()) {
            throw new IllegalArgumentException("unbalanced HTML in message template");
        }
    }

    private void validateVariables(MessageType type, String template) {
        Matcher matcher = VARIABLE.matcher(template);
        while (matcher.find()) {
            if (!isAllowed(type, matcher.group(1))) {
                throw new IllegalArgumentException("unsupported template variable: " + matcher.group(1));
            }
        }
        String withoutVariables = VARIABLE.matcher(template).replaceAll("");
        if (withoutVariables.contains("{{") || withoutVariables.contains("}}")) {
            throw new IllegalArgumentException("malformed template variable");
        }
    }

    private boolean isAllowed(MessageType type, String variable) {
        //the guest link of a cancelled reservation is revoked
        if (type == MessageType.D7_CANCELLATION && variable.equals("reservationLink")) return false;
        //the arrival PIN is no longer valid when the departure PIN is reissued
        if (type == MessageType.D4A_DEPARTURE_PIN && variable.equals("arrivalCode")) return false;
        if (TYPED_VARIABLES.containsKey(variable)) return TYPED_VARIABLES.get(variable).contains(type);
        return VARIABLES.contains(variable);
    }

    private String renderText(String template, Map<String, String> values) {
        Matcher matcher = VARIABLE.matcher(template);
        StringBuffer rendered = new StringBuffer();
        while (matcher.find()) {
            String value = values.get(matcher.group(1));
            if (value == null) {
                throw new IllegalArgumentException("missing template value: " + matcher.group(1));
            }
            matcher.appendReplacement(rendered, Matcher.quoteReplacement(value.replace("\r", " ").replace("\n", " ")));
        }
        matcher.appendTail(rendered);
        return rendered.toString();
    }

    private String renderHtml(String template, Map<String, String> values) {
        Matcher matcher = VARIABLE.matcher(template);
        StringBuffer rendered = new StringBuffer();
        while (matcher.find()) {
            String value = values.get(matcher.group(1));
            if (value == null) {
                throw new IllegalArgumentException("missing template value: " + matcher.group(1));
            }
            String escaped = matcher.group(1).equals("reservationLink")
                    ? value.replace("&", "&amp;").replace("\"", "%22") : escapeHtml(value);
            matcher.appendReplacement(rendered, Matcher.quoteReplacement(escaped));
        }
        matcher.appendTail(rendered);
        return rendered.toString();
    }

    private String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
