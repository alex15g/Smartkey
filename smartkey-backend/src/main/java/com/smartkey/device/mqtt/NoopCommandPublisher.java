package com.smartkey.device.mqtt;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.smartkey.device.service.CommandPublisher;
import com.smartkey.device.service.PublishFailedException;

//without a broker nothing leaves the backend, the commands stay in the outbox and finally fail
//failing loudly is safer than pretending that the box got the unlock
@Component
@ConditionalOnProperty(prefix = "smartkey.mqtt", name = "enabled", havingValue = "false", matchIfMissing = true)
public class NoopCommandPublisher implements CommandPublisher {

    @Override
    public void publish(String topic, String payload) {
        throw new PublishFailedException("mqtt is disabled (smartkey.mqtt.enabled=false)");
    }

    @Override
    public void publishAtMostOnce(String topic, String payload) {
        throw new PublishFailedException("mqtt is disabled (smartkey.mqtt.enabled=false)");
    }
}
