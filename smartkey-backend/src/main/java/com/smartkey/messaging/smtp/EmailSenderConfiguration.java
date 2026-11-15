package com.smartkey.messaging.smtp;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.smartkey.messaging.config.MessagingProperties;

import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

@Configuration
public class EmailSenderConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "smartkey.messaging.smtp", name = "enabled", havingValue = "true")
    JavaMailSender javaMailSender(MessagingProperties properties) {
        MessagingProperties.Smtp smtp = properties.getSmtp();
        if (isBlank(smtp.getHost()) || isBlank(smtp.getUsername()) || isBlank(smtp.getPassword())
                || isBlank(smtp.getFrom()) || smtp.getPort() < 1 || smtp.getPort() > 65535) {
            throw new IllegalStateException("SMTP host, port, username, password and sender are required when enabled");
        }
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(smtp.getHost());
        sender.setPort(smtp.getPort());
        sender.setUsername(smtp.getUsername());
        sender.setPassword(smtp.getPassword());
        sender.setDefaultEncoding("UTF-8");
        sender.getJavaMailProperties().put("mail.smtp.auth", "true");
        sender.getJavaMailProperties().put("mail.smtp.starttls.enable", Boolean.toString(smtp.isStartTls()));
        sender.getJavaMailProperties().put("mail.smtp.starttls.required", Boolean.toString(smtp.isStartTls()));
        sender.getJavaMailProperties().put("mail.smtp.connectiontimeout", "10000");
        sender.getJavaMailProperties().put("mail.smtp.timeout", "15000");
        sender.getJavaMailProperties().put("mail.smtp.writetimeout", "15000");
        return sender;
    }

    @Bean
    @ConditionalOnProperty(prefix = "smartkey.messaging.smtp", name = "enabled", havingValue = "true")
    EmailSender smtpEmailSender(JavaMailSender sender, MessagingProperties properties) {
        return new SmtpEmailSender(sender, properties);
    }

    @Bean
    @ConditionalOnMissingBean(EmailSender.class)
    EmailSender unconfiguredEmailSender() {
        return new EmailSender() {
            @Override
            public void send(java.util.UUID messageId, String recipient,
                             com.smartkey.messaging.domain.EmailContent content) {
                throw new MailDeliveryException("SMTP_NOT_CONFIGURED", false);
            }

            @Override
            public boolean isConfigured() {
                return false;
            }
        };
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
