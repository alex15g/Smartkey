package com.smartkey.device.service;

//the broker did not confirm an account change, the category is safe to show and to store
public class CredentialBrokerException extends RuntimeException {

    private final String category;

    public CredentialBrokerException(String category) {
        super(category);
        this.category = category;
    }

    public String category() {
        return category;
    }
}
