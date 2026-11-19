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
                "CONFIRMED");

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
                Instant.parse("2026-11-12T10:00:00Z"), Instant.parse("2026-11-14T12:00:00Z"), data.status());
        assertThat(lateService.scheduledAt(MessageType.D3_ARRIVAL_INSTRUCTIONS, lateData)).isEqualTo(now);
    }
}
