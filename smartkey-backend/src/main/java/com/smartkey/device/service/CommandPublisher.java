package com.smartkey.device.service;

//how a command leaves the backend, mqtt is only one implementation
public interface CommandPublisher {

    //throws when the broker did not take the message
    void publish(String topic, String payload);

    //qos 0: a box that is not connected never gets the message later, used for the time
    //throws when the broker did not take the message
    void publishAtMostOnce(String topic, String payload);
}
