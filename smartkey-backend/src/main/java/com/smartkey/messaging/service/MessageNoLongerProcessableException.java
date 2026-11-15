package com.smartkey.messaging.service;

public class MessageNoLongerProcessableException extends RuntimeException {
    public MessageNoLongerProcessableException() {
        super("MESSAGE_NOT_PROCESSING");
    }
}
