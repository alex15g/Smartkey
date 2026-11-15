package com.smartkey.messaging.smtp;

import java.util.UUID;

import com.smartkey.messaging.domain.EmailContent;

public interface EmailSender {
    void send(UUID messageId, String recipient, EmailContent content);

    default boolean isConfigured() {
        return true;
    }
}
