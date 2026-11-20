package com.smartkey.device.service;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//unlock ttl: how long a command is worth sending, a late unlock is dangerous
//ack timeout: how long we wait for the ack before sending again
//unlock grace: a door opening is expected this long after an unlock
//dead letter retention: placeholder of 90 days until the legal period is decided (DEC-11)
//invalid values stop the application at startup because binding fails
@ConfigurationProperties(prefix = "smartkey.device")
public record DeviceProperties(
        @DefaultValue("90s") Duration unlockTtl,
        @DefaultValue("15s") Duration ackTimeout,
        @DefaultValue("5") int maxAttempts,
        @DefaultValue("90s") Duration heartbeatTimeout,
        @DefaultValue("2m") Duration unlockGrace,
        @DefaultValue("20") int dispatchBatch,
        @DefaultValue("7d") Duration dedupRetention,
        @DefaultValue("30d") Duration commandRetention,
        @DefaultValue("90d") Duration deadLetterRetention) {

    //the requeue and the dispatch jobs run every second, a retry can wait one tick of each
    static final Duration SCHEDULING_DELAY_PER_ATTEMPT = Duration.ofSeconds(2);

    public DeviceProperties {
        requirePositive("unlock-ttl", unlockTtl);
        requirePositive("ack-timeout", ackTimeout);
        requirePositive("heartbeat-timeout", heartbeatTimeout);
        requirePositive("unlock-grace", unlockGrace);
        requirePositive("dedup-retention", dedupRetention);
        requirePositive("command-retention", commandRetention);
        requirePositive("dead-letter-retention", deadLetterRetention);
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("smartkey.device.max-attempts must be at least 1, was " + maxAttempts);
        }
        if (dispatchBatch < 1) {
            throw new IllegalArgumentException("smartkey.device.dispatch-batch must be at least 1, was " + dispatchBatch);
        }
        Duration lifecycle = ackTimeout.plus(SCHEDULING_DELAY_PER_ATTEMPT).multipliedBy(maxAttempts);
        if (lifecycle.compareTo(unlockTtl) > 0) {
            throw new IllegalArgumentException("smartkey.device.max-attempts x (ack-timeout + "
                    + SCHEDULING_DELAY_PER_ATTEMPT.toSeconds() + "s scheduling) = " + lifecycle.toSeconds()
                    + "s must fit within smartkey.device.unlock-ttl = " + unlockTtl.toSeconds() + "s");
        }
    }

    private static void requirePositive(String name, Duration value) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("smartkey.device." + name + " must be a positive duration, was " + value);
        }
    }
}
