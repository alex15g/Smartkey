package com.smartkey.messaging.smtp;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import com.smartkey.messaging.config.MessagingProperties;

class EmailSenderConfigurationTest {

    @Test
    void requiresStartTlsWhenConfigured() {
        MessagingProperties properties = new MessagingProperties();
        MessagingProperties.Smtp smtp = properties.getSmtp();
        smtp.setHost("smtp.gmail.com");
        smtp.setPort(587);
        smtp.setUsername("sender@example.com");
        smtp.setPassword("test-password");
        smtp.setFrom("sender@example.com");
        smtp.setStartTls(true);

        JavaMailSenderImpl sender = (JavaMailSenderImpl) new EmailSenderConfiguration().javaMailSender(properties);

        assertThat(sender.getJavaMailProperties().getProperty("mail.smtp.starttls.enable")).isEqualTo("true");
        assertThat(sender.getJavaMailProperties().getProperty("mail.smtp.starttls.required")).isEqualTo("true");
    }
}
