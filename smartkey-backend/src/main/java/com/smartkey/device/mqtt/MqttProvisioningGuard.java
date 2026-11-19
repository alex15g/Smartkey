package com.smartkey.device.mqtt;

import java.util.Set;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

//outside development a box must get its own broker account, a broker without provisioning stops the startup
@Component
@ConditionalOnProperty(prefix = "smartkey.mqtt", name = "enabled", havingValue = "true")
public class MqttProvisioningGuard {

    public MqttProvisioningGuard(MqttProvisioningProperties provisioning, Environment environment) {
        boolean development = Set.of(environment.getActiveProfiles()).contains("development");
        if (!development && !provisioning.enabled()) {
            throw new IllegalStateException("per-device mqtt provisioning (smartkey.mqtt.provisioning.enabled) "
                    + "is required outside the development profile");
        }
    }
}
