package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import com.smartkey.device.service.DeviceProperties;

//the runner binds the properties like the application does, a failed context is a failed startup
class DevicePropertiesValidationTest {

    @Configuration
    @EnableConfigurationProperties(DeviceProperties.class)
    static class DeviceConfig {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(DeviceConfig.class);

    @Test
    void defaultsAreValid() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            DeviceProperties properties = context.getBean(DeviceProperties.class);
            assertThat(properties.unlockTtl()).isEqualTo(Duration.ofSeconds(90));
            assertThat(properties.ackTimeout()).isEqualTo(Duration.ofSeconds(15));
            assertThat(properties.maxAttempts()).isEqualTo(5);
        });
    }

    @Test
    void validCustomTimingStarts() {
        runner.withPropertyValues("smartkey.device.unlock-ttl=2m", "smartkey.device.ack-timeout=20s",
                        "smartkey.device.max-attempts=4")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void attemptsThatExactlyFillTheTtlAreAccepted() {
        //3 x (28s + 2s scheduling) = 90s
        runner.withPropertyValues("smartkey.device.ack-timeout=28s", "smartkey.device.max-attempts=3")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void attemptsOneSecondOverTheTtlStopTheStartup() {
        //3 x (29s + 2s scheduling) = 93s
        runner.withPropertyValues("smartkey.device.ack-timeout=29s", "smartkey.device.max-attempts=3")
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .hasMessageContaining("smartkey.device.max-attempts x (ack-timeout")
                        .hasMessageContaining("93s").hasMessageContaining("unlock-ttl = 90s"));
    }

    @Test
    void retriesThatOutliveTheUnlockTtlStopTheStartup() {
        runner.withPropertyValues("smartkey.device.unlock-ttl=30s")
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .hasMessageContaining("85s must fit within smartkey.device.unlock-ttl = 30s"));
        runner.withPropertyValues("smartkey.device.max-attempts=10")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void zeroAndNegativeValuesStopTheStartup() {
        assertFailsWith("smartkey.device.ack-timeout=0s", "smartkey.device.ack-timeout must be a positive duration");
        assertFailsWith("smartkey.device.ack-timeout=-5s", "smartkey.device.ack-timeout must be a positive duration");
        assertFailsWith("smartkey.device.unlock-ttl=0s", "smartkey.device.unlock-ttl must be a positive duration");
        assertFailsWith("smartkey.device.max-attempts=0", "smartkey.device.max-attempts must be at least 1");
        assertFailsWith("smartkey.device.max-attempts=-1", "smartkey.device.max-attempts must be at least 1");
        assertFailsWith("smartkey.device.heartbeat-timeout=0s", "heartbeat-timeout must be a positive duration");
        assertFailsWith("smartkey.device.dispatch-batch=0", "smartkey.device.dispatch-batch must be at least 1");
        assertFailsWith("smartkey.device.dedup-retention=0s", "dedup-retention must be a positive duration");
    }

    @Test
    void singleAttemptIsTheSmallestValidRetryPolicy() {
        runner.withPropertyValues("smartkey.device.max-attempts=1", "smartkey.device.ack-timeout=1ms")
                .run(context -> assertThat(context).hasNotFailed());
    }

    private void assertFailsWith(String property, String message) {
        runner.withPropertyValues(property)
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause().hasMessageContaining(message));
    }
}
