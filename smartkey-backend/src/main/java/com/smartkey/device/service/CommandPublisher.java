package com.smartkey.device.service;

//how a command leaves the backend, mqtt is only one implementation
public interface CommandPublisher {

    //throws when the broker did not take the message
    void publish(String topic, String payload);
}
