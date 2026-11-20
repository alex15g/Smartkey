package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import com.smartkey.device.service.DeviceProperties;

class DevicePropertiesTest {

    @Test
    void deadLetterRetentionDefaultsToNinetyDays() {
        DeviceProperties properties = bind(Map.of("smartkey.device.max-attempts", "5"));

        assertThat(properties.deadLetterRetention()).isEqualTo(Duration.ofDays(90));
    }

    @Test
    void deadLetterRetentionCanBeConfigured() {
        DeviceProperties properties = bind(Map.of("smartkey.device.dead-letter-retention", "30d"));

        assertThat(properties.deadLetterRetention()).isEqualTo(Duration.ofDays(30));
    }

    @Test
    void nonPositiveDeadLetterRetentionIsRejected() {
        assertThatThrownBy(() -> new DeviceProperties(Duration.ofSeconds(90), Duration.ofSeconds(15), 5,
                Duration.ofSeconds(90), Duration.ofMinutes(2), 20, Duration.ofDays(7), Duration.ofDays(30),
                Duration.ZERO)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dead-letter-retention");
        assertThatThrownBy(() -> bind(Map.of("smartkey.device.dead-letter-retention", "-1d")))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    private DeviceProperties bind(Map<String, String> source) {
        return new Binder(new MapConfigurationPropertySource(source)).bind("smartkey.device", DeviceProperties.class)
                .get();
    }
}
