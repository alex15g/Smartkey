package com.smartkey.messaging.smtp;

import java.util.UUID;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import com.smartkey.messaging.config.MessagingProperties;
import com.smartkey.messaging.domain.EmailContent;

public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender sender;
    private final MessagingProperties properties;

    public SmtpEmailSender(JavaMailSender sender, MessagingProperties properties) {
        this.sender = sender;
        this.properties = properties;
    }

    @Override
    public void send(UUID messageId, String recipient, EmailContent content) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(properties.getSmtp().getFrom());
            helper.setTo(recipient);
            helper.setSubject(content.subject());
            helper.setText(content.htmlBody(), true);
            message.setHeader("Message-ID", "<" + messageId + "@smartkey>");
            sender.send(message);
        } catch (MailAuthenticationException | MailParseException | MailPreparationException ex) {
            throw new MailDeliveryException("SMTP_PERMANENT_REJECTION", false);
        } catch (MailException ex) {
            throw new MailDeliveryException("SMTP_TEMPORARY_FAILURE", true);
        } catch (MessagingException ex) {
            throw new MailDeliveryException("SMTP_MESSAGE_INVALID", false);
        }
    }
}
