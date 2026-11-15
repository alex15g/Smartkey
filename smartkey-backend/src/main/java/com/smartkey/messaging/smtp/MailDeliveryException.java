package com.smartkey.messaging.smtp;

public class MailDeliveryException extends RuntimeException {

    private final String category;
    private final boolean transientFailure;

    public MailDeliveryException(String category, boolean transientFailure) {
        super(category);
        this.category = category;
        this.transientFailure = transientFailure;
    }

    public String category() { return category; }
    public boolean transientFailure() { return transientFailure; }
}
