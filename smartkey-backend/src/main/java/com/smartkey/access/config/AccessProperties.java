package com.smartkey.access.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//pepper is base64 and comes from the environment, device key protects the scan endpoint
//lockout window: max failed attempts within this time lock the cabin, and the lock lasts this long (as the firmware)
//arrival cutoff lead: how long before check-out the arrival code stops working
//how long after check-out the departure still works is smartkey.reservation.departure-grace
@ConfigurationProperties(prefix = "smartkey.access")
public record AccessProperties(
        String pepper,
        String deviceKey,
        @DefaultValue("5") int maxFailedAttempts,
        @DefaultValue("5m") Duration lockoutWindow,
        @DefaultValue("2h") Duration departureLead) {
}
