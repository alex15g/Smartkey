package com.smartkey.device.mqtt;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//mqtt is off by default, commands then wait in the outbox and fail after the attempts
//outside the development profile the broker url must be ssl://, the truststore holds the broker ca
@ConfigurationProperties(prefix = "smartkey.mqtt")
public record MqttProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("tcp://localhost:1883") String brokerUrl,
        @DefaultValue("smartkey-backend") String clientId,
        String username,
        String password,
        @DefaultValue("5s") Duration retryInterval,
        @DefaultValue("5s") Duration publishTimeout,
        String truststorePath,
        String truststorePassword) {
}
