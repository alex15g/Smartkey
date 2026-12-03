package com.smartkey.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartkey.messaging.config.MessagingProperties;
import com.smartkey.messaging.domain.GuestMessageRepository;
import com.smartkey.messaging.domain.ReservationMessageData;
import com.smartkey.messaging.service.GuestMessageService;
import com.smartkey.messaging.service.MessagePayloadCipher;
import com.smartkey.messaging.service.MessageTemplateRenderer;
import com.smartkey.messaging.service.MessageTemplateService;
import com.smartkey.messaging.domain.MessageType;

class GuestMessageScheduleTest {

    @Test
    void calculatesScheduleInConfiguredTimezoneAndClampsLateSchedulesToNow() {
        Instant now = Instant.parse("2026-11-13T10:00:00Z");
        MessagingProperties properties = new MessagingProperties();
        properties.setTimezone("Europe/Paris");
        properties.setInstructionsLead(Duration.ofHours(48));
        properties.setArrivalTime(LocalTime.of(9, 0));
        properties.setDepartureLead(Duration.ofHours(24));
        GuestMessageService service = new GuestMessageService(mock(GuestMessageRepository.class),
                mock(MessageTemplateService.class), new MessageTemplateRenderer(),
                mock(MessagePayloadCipher.class), properties, null,
                new ObjectMapper(), Clock.fixed(now, ZoneOffset.UTC), mock(ApplicationEventPublisher.class));
        ReservationMessageData data = new ReservationMessageData(java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "Guest", "guest@example.test", 2,
                "Cabin", Instant.parse("2026-11-15T16:00:00Z"), Instant.parse("2026-11-18T12:00:00Z"),
                "CONFIRMED", null);

        assertThat(service.scheduledAt(MessageType.D3_ARRIVAL_INSTRUCTIONS, data))
                .isEqualTo(Instant.parse("2026-11-13T16:00:00Z"));
        assertThat(service.scheduledAt(MessageType.D4_ACCESS_CODES, data))
                .isEqualTo(Instant.parse("2026-11-15T08:00:00Z"));
        assertThat(service.scheduledAt(MessageType.D5_DEPARTURE_REMINDER, data))
                .isEqualTo(Instant.parse("2026-11-17T12:00:00Z"));
        assertThat(service.scheduledAt(MessageType.D6_POST_STAY_REVIEW, data))
                .isEqualTo(Instant.parse("2026-11-13T11:00:00Z"));

        //cancellation, change and payment reminder messages are due immediately
        assertThat(service.scheduledAt(MessageType.D7_CANCELLATION, data)).isEqualTo(now);
        assertThat(service.scheduledAt(MessageType.D7_RESERVATION_CHANGED, data)).isEqualTo(now);
        assertThat(service.scheduledAt(MessageType.D7_PAYMENT_REMINDER, data)).isEqualTo(now);

        MessagingProperties lateProperties = new MessagingProperties();
        lateProperties.setTimezone("UTC");
        GuestMessageService lateService = new GuestMessageService(mock(GuestMessageRepository.class),
                mock(MessageTemplateService.class), new MessageTemplateRenderer(),
                mock(MessagePayloadCipher.class), lateProperties, null,
                new ObjectMapper(), Clock.fixed(now, ZoneOffset.UTC), mock(ApplicationEventPublisher.class));
        ReservationMessageData lateData = new ReservationMessageData(data.reservationId(), data.cabinId(),
                data.ownerId(), data.guestName(), data.guestEmail(), data.guestCount(), data.cabinName(),
                Instant.parse("2026-11-12T10:00:00Z"), Instant.parse("2026-11-14T12:00:00Z"), data.status(), null);
        assertThat(lateService.scheduledAt(MessageType.D3_ARRIVAL_INSTRUCTIONS, lateData)).isEqualTo(now);
    }

    //r12: the access code email leaves at the arrival time of the property zone, not of the global zone
    @Test
    void propertyTimezoneWinsOverTheGlobalMessagingTimezone() {
        Instant now = Instant.parse("2026-11-13T10:00:00Z");
        MessagingProperties properties = new MessagingProperties();
        properties.setTimezone("UTC");
        GuestMessageService service = new GuestMessageService(mock(GuestMessageRepository.class),
                mock(MessageTemplateService.class), new MessageTemplateRenderer(),
                mock(MessagePayloadCipher.class), properties, null,
                new ObjectMapper(), Clock.fixed(now, ZoneOffset.UTC), mock(ApplicationEventPublisher.class));
        ReservationMessageData bucharest = stay("Europe/Bucharest");

        //09:00 in Bucharest (UTC+2 in november) is 07:00 UTC, the global zone would give 09:00 UTC
        assertThat(service.scheduledAt(MessageType.D4_ACCESS_CODES, bucharest))
                .isEqualTo(Instant.parse("2026-11-15T07:00:00Z"));
        //lead times before arrival and departure do not depend on a zone
        assertThat(service.scheduledAt(MessageType.D3_ARRIVAL_INSTRUCTIONS, bucharest))
                .isEqualTo(Instant.parse("2026-11-13T16:00:00Z"));
        assertThat(service.scheduledAt(MessageType.D5_DEPARTURE_REMINDER, bucharest))
                .isEqualTo(Instant.parse("2026-11-17T12:00:00Z"));
        //a check-in late in the evening in utc is already the next day in the property
        ReservationMessageData lateEvening = new ReservationMessageData(bucharest.reservationId(),
                bucharest.cabinId(), bucharest.ownerId(), "Guest", "guest@example.test", 2, "Cabin",
                Instant.parse("2026-11-15T22:30:00Z"), Instant.parse("2026-11-18T12:00:00Z"), "CONFIRMED",
                "Europe/Bucharest");
        assertThat(service.scheduledAt(MessageType.D4_ACCESS_CODES, lateEvening))
                .isEqualTo(Instant.parse("2026-11-16T07:00:00Z"));
        //a broken stored zone falls back to the global one instead of failing the schedule
        assertThat(service.scheduledAt(MessageType.D4_ACCESS_CODES, stay("Not/AZone")))
                .isEqualTo(Instant.parse("2026-11-15T09:00:00Z"));
    }

    private static ReservationMessageData stay(String timezone) {
        return new ReservationMessageData(java.util.UUID.randomUUID(), java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), "Guest", "guest@example.test", 2, "Cabin",
                Instant.parse("2026-11-15T16:00:00Z"), Instant.parse("2026-11-18T12:00:00Z"), "CONFIRMED", timezone);
    }
}
