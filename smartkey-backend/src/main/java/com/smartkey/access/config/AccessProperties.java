package com.smartkey.access.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//pepper is base64 and comes from the environment, device key protects the scan endpoint
//arrival cutoff lead: how long before check-out the arrival code stops working
//departure grace: how long after check-out the departure still works
@ConfigurationProperties(prefix = "smartkey.access")
public record AccessProperties(
        String pepper,
        String deviceKey,
        @DefaultValue("5") int maxFailedAttempts,
        @DefaultValue("10m") Duration lockoutWindow,
        @DefaultValue("2h") Duration departureLead,
        @DefaultValue("2h") Duration departureGrace) {
}
