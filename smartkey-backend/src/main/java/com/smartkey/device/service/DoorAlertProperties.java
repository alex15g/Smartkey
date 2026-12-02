package com.smartkey.device.service;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//open limit: how long a door may stay open before the owner is alerted
@ConfigurationProperties(prefix = "smartkey.door-alert")
public record DoorAlertProperties(@DefaultValue("5m") Duration openLimit) {

    public DoorAlertProperties {
        if (openLimit == null || openLimit.isZero() || openLimit.isNegative()) {
            throw new IllegalArgumentException("smartkey.door-alert.open-limit must be a positive duration");
        }
    }
}
