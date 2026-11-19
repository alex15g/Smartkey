package com.smartkey.device.mqtt;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//admin account of the broker dynamic security plugin, used only to create, rotate and disable box accounts
//it connects to the same broker url and truststore as the runtime connection
@ConfigurationProperties(prefix = "smartkey.mqtt.provisioning")
public record MqttProvisioningProperties(
        @DefaultValue("false") boolean enabled,
        String adminUsername,
        String adminPassword,
        @DefaultValue("smartkey-provisioning") String clientId,
        @DefaultValue("5s") Duration timeout) {
}
