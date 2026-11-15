package com.smartkey.messaging.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import com.smartkey.access.service.AccessCodeService;
import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.messaging.config.MessagingProperties;
import com.smartkey.messaging.domain.GuestMessageRepository;
import com.smartkey.messaging.smtp.EmailSender;
import com.smartkey.reservation.service.ReservationGateway;

class GuestMessageRetryTest {

    private static final Instant NOW = Instant.parse("2026-11-13T10:00:00Z");

    @Test
    void usesExponentialIntervalsFromTheConfiguredBase() {
        GuestMessageDispatcher dispatcher = dispatcher(Duration.ofSeconds(15));

        assertThat(dispatcher.retryAt(1)).isEqualTo(NOW.plusSeconds(15));
        assertThat(dispatcher.retryAt(2)).isEqualTo(NOW.plusSeconds(30));
        assertThat(dispatcher.retryAt(3)).isEqualTo(NOW.plusSeconds(60));
        assertThat(dispatcher.retryAt(4)).isEqualTo(NOW.plusSeconds(120));
    }

    @Test
    void capsVeryLongRetryIntervalsAtSixHours() {
        GuestMessageDispatcher dispatcher = dispatcher(Duration.ofHours(2));

        assertThat(dispatcher.retryAt(3)).isEqualTo(NOW.plus(Duration.ofHours(6)));
        assertThat(dispatcher.retryAt(4)).isEqualTo(NOW.plus(Duration.ofHours(6)));
    }

    private GuestMessageDispatcher dispatcher(Duration retryBase) {
        MessagingProperties properties = new MessagingProperties();
        properties.setRetryBase(retryBase);
        return new GuestMessageDispatcher(mock(GuestMessageRepository.class), mock(GuestMessageService.class),
                mock(EmailSender.class), mock(AccessCodeService.class), mock(ReservationGateway.class),
                mock(CabinGateway.class), properties, Clock.fixed(NOW, ZoneOffset.UTC),
                mock(PlatformTransactionManager.class));
    }
}
