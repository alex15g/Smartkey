package com.smartkey.device.mqtt;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.smartkey.device.service.CommandPublisher;

//publisher used when the broker is configured
@Component
@ConditionalOnProperty(prefix = "smartkey.mqtt", name = "enabled", havingValue = "true")
public class MqttCommandPublisher implements CommandPublisher {

    private final MqttConnection connection;

    public MqttCommandPublisher(MqttConnection connection) {
        this.connection = connection;
    }

    @Override
    public void publish(String topic, String payload) {
        connection.publish(topic, payload);
    }

    @Override
    public void publishAtMostOnce(String topic, String payload) {
        connection.publishAtMostOnce(topic, payload);
    }
}
