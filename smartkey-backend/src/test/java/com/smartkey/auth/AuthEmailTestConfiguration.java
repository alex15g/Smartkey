package com.smartkey.auth;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.smtp.EmailSender;

@TestConfiguration
public class AuthEmailTestConfiguration {

    @Bean
    @Primary
    CapturingEmailSender capturingEmailSender() {
        return new CapturingEmailSender();
    }

    static class CapturingEmailSender implements EmailSender {
        private final Map<String, EmailContent> sent = new ConcurrentHashMap<>();

        @Override
        public void send(UUID messageId, String recipient, EmailContent content) {
            sent.put(recipient, content);
        }

        @Override
        public boolean isConfigured() {
            return true;
        }

        String actionLinkFor(String email) {
            String html = sent.get(email).htmlBody();
            int start = html.indexOf("href=\"") + 6;
            int end = html.indexOf('"', start);
            return html.substring(start, end);
        }
    }
}
