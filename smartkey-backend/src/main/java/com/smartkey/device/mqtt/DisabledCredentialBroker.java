package com.smartkey.device.mqtt;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.smartkey.device.service.CredentialBrokerException;
import com.smartkey.device.service.DeviceCredentialBroker;

//development and tests without a dynamic security broker: boxes register, their accounts stay PENDING
@Component
@ConditionalOnProperty(prefix = "smartkey.mqtt.provisioning", name = "enabled", havingValue = "false", matchIfMissing = true)
public class DisabledCredentialBroker implements DeviceCredentialBroker {

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public void upsertDevice(String deviceId, String password) {
        throw new CredentialBrokerException("PROVISIONING_DISABLED");
    }

    @Override
    public void disableDevice(String deviceId) {
        throw new CredentialBrokerException("PROVISIONING_DISABLED");
    }
}
