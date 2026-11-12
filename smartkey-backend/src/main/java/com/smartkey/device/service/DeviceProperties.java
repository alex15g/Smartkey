package com.smartkey.device.service;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//unlock ttl: how long a command is worth sending, a late unlock is dangerous
//ack timeout: how long we wait for the ack before sending again
//unlock grace: a door opening is expected this long after an unlock
@ConfigurationProperties(prefix = "smartkey.device")
public record DeviceProperties(
        @DefaultValue("30s") Duration unlockTtl,
        @DefaultValue("15s") Duration ackTimeout,
        @DefaultValue("5") int maxAttempts,
        @DefaultValue("90s") Duration heartbeatTimeout,
        @DefaultValue("2m") Duration unlockGrace,
        @DefaultValue("20") int dispatchBatch,
        @DefaultValue("7d") Duration dedupRetention,
        @DefaultValue("30d") Duration commandRetention) {
}
