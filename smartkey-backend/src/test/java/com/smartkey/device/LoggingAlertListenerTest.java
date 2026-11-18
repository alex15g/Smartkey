package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.mockito.ArgumentCaptor;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.DeviceEventRepository;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.service.DeviceAlertEvent;
import com.smartkey.device.service.DeviceEventRecorder;
import com.smartkey.device.service.LoggingAlertListener;

class LoggingAlertListenerTest {

    @Test
    void alertLogContainsOnlySafeStructuredFields() {
        Logger logger = (Logger) LoggerFactory.getLogger(LoggingAlertListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        String sensitiveDetail = "pin=123456 mqtt-password=hidden arbitrary payload\n" + "x".repeat(300);
        DeviceEventRepository events = mock(DeviceEventRepository.class);
        doAnswer(invocation -> {
            DeviceEvent event = invocation.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(event, "id", UUID.randomUUID());
            return event;
        }).when(events).save(any(DeviceEvent.class));
        KeyBox box = mock(KeyBox.class);
        when(box.getId()).thenReturn(UUID.randomUUID());
        when(box.getOwnerId()).thenReturn(UUID.randomUUID());
        when(box.getDeviceId()).thenReturn("device-1");
        ApplicationEventPublisher publisher = event -> new LoggingAlertListener().onAlert((DeviceAlertEvent) event);
        try {
            new DeviceEventRecorder(events, publisher, java.time.Clock.systemUTC())
                    .record(box, 2, EventType.TAMPER, Instant.now(), sensitiveDetail);
        } finally {
            logger.detachAppender(appender);
        }

        ILoggingEvent logged = appender.list.get(0);
        assertThat(logged.getFormattedMessage()).isEqualTo("device alert").doesNotContain(sensitiveDetail, "123456", "hidden");
        assertThat(logged.getArgumentArray()).isNull();
        assertThat(logged.getKeyValuePairs()).extracting("key")
                .containsExactly("eventType", "deviceId", "keyBoxId", "slotNumber");
        ArgumentCaptor<DeviceEvent> savedEvent = ArgumentCaptor.forClass(DeviceEvent.class);
        verify(events).save(savedEvent.capture());
        assertThat(savedEvent.getValue().getDetail()).isNull();
    }
}
