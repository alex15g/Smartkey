package com.smartkey.messaging.service;

import java.util.EnumMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.smartkey.messaging.domain.MessageType;

@Component
public class DefaultMessageTemplates {

    private final Map<MessageType, TemplateText> templates = new EnumMap<>(MessageType.class);

    public DefaultMessageTemplates() {
        templates.put(MessageType.D2_CONFIRMATION, new TemplateText(
                "Reservation confirmed: {{cabinName}}",
                "<p>Hello {{guestName}},</p><p>Your reservation at {{cabinName}} is confirmed.</p>"
                        + "<p>{{checkIn}} to {{checkOut}} for {{guestCount}} guest(s).</p>"
                        + "<p><a href=\"{{reservationLink}}\">View reservation details</a></p>"));
        templates.put(MessageType.D2A_REQUEST_RECEIVED, new TemplateText(
                "Reservation request received: {{cabinName}}",
                "<p>Hello {{guestName}},</p><p>We received your request for {{cabinName}}.</p>"
                        + "<p>{{checkIn}} to {{checkOut}} for {{guestCount}} guest(s).</p>"
                        + "<p>The host will review it and you will receive another email when it is confirmed.</p>"
                        + "<p><a href=\"{{reservationLink}}\">View your request</a></p>"));
        templates.put(MessageType.D3_ARRIVAL_INSTRUCTIONS, new TemplateText(
                "Arrival instructions for {{cabinName}}",
                "<p>Hello {{guestName}},</p><p>{{checkInInstructions}}</p>"
                        + "<p>{{cabinName}}</p><p><a href=\"{{reservationLink}}\">View reservation details</a></p>"));
        templates.put(MessageType.D4_ACCESS_CODES, new TemplateText(
                "Arrival and departure access for {{cabinName}}",
                "<p>Hello {{guestName}},</p><p>Your Arrival PIN is {{arrivalCode}}. Use it once to collect the key.</p>"
                        + "<p>Your Departure PIN is {{departureCode}}. It becomes usable after the key is removed."
                        + " Returning the key with this PIN ends the stay; keep the key if leaving temporarily.</p>"
                        + "<p>{{checkInInstructions}}</p>"
                        + "<p><a href=\"{{reservationLink}}\">View reservation details</a></p>"));
        templates.put(MessageType.D4A_DEPARTURE_PIN, new TemplateText(
                "New departure PIN for {{cabinName}}",
                "<p>Hello {{guestName}},</p><p>The host issued a new Departure PIN: {{departureCode}}.</p>"
                        + "<p>It works from {{departureFrom}} until {{departureUntil}}, after the key is removed."
                        + " Your previous PINs no longer work.</p>"
                        + "<p>{{checkOutInstructions}}</p>"
                        + "<p><a href=\"{{reservationLink}}\">View reservation details</a></p>"));
        templates.put(MessageType.D5_DEPARTURE_REMINDER, new TemplateText(
                "Departure reminder for {{cabinName}}",
                "<p>Hello {{guestName}},</p><p>Checkout is scheduled for {{checkOut}}.</p>"
                        + "<p>{{checkOutInstructions}} Use the Departure PIN you received earlier."
                        + " Do not return the key if you are leaving temporarily.</p>"
                        + "<p><a href=\"{{reservationLink}}\">View reservation details</a></p>"));
        templates.put(MessageType.D6_POST_STAY_REVIEW, new TemplateText(
                "Thank you for staying at {{cabinName}}",
                "<p>Hello {{guestName}}, thank you for your stay at {{cabinName}}.</p>"
                        + "<p>We would appreciate it if you could leave us a review.</p>"));
        templates.put(MessageType.D7_CANCELLATION, new TemplateText(
                "Reservation cancelled: {{cabinName}}",
                "<p>Hello {{guestName}},</p><p>Your reservation at {{cabinName}} for {{checkIn}} to {{checkOut}}"
                        + " has been cancelled.</p><p>If you did not expect this, please contact the host.</p>"));
        templates.put(MessageType.D7_RESERVATION_CHANGED, new TemplateText(
                "Reservation updated: {{cabinName}}",
                "<p>Hello {{guestName}},</p><p>Your reservation at {{cabinName}} was updated.</p>"
                        + "<p>{{checkIn}} to {{checkOut}} for {{guestCount}} guest(s). Total price: {{totalPrice}}.</p>"
                        + "<p><a href=\"{{reservationLink}}\">View reservation details</a></p>"));
        templates.put(MessageType.D7_PAYMENT_REMINDER, new TemplateText(
                "Payment reminder for {{cabinName}}",
                "<p>Hello {{guestName}},</p><p>A payment of {{amountDue}} for your reservation at {{cabinName}}"
                        + " is due on {{dueDate}}. Total price: {{totalPrice}}.</p>"
                        + "<p><a href=\"{{reservationLink}}\">View payment details</a></p>"));
        templates.put(MessageType.D7_STAY_TIME_DECISION, new TemplateText(
                "Your {{requestKind}} request: {{decision}}",
                "<p>Hello {{guestName}},</p><p>Your {{requestKind}} request for {{requestedTime}} at {{cabinName}}"
                        + " was {{decision}}.</p><p>Your stay: {{checkIn}} to {{checkOut}}.</p>"
                        + "<p>Any supplement is agreed directly with the host.</p>"
                        + "<p><a href=\"{{reservationLink}}\">View reservation details</a></p>"));
    }

    public TemplateText get(MessageType type) {
        return templates.get(type);
    }

    public Map<MessageType, TemplateText> all() {
        return Map.copyOf(templates);
    }

    public record TemplateText(String subject, String body) {
    }
}
