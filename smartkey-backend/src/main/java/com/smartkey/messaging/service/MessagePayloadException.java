package com.smartkey.messaging.service;

public class MessagePayloadException extends RuntimeException {

    private final String category;

    public MessagePayloadException(String category) {
        super(category);
        this.category = category;
    }

    public String category() {
        return category;
    }
}
