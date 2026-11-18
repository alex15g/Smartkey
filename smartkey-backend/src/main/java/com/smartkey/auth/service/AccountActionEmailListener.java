package com.smartkey.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.smtp.EmailSender;
import com.smartkey.messaging.smtp.MailDeliveryException;

@Component
public class AccountActionEmailListener {

    private static final Logger log = LoggerFactory.getLogger(AccountActionEmailListener.class);
    private final EmailSender emailSender;

    public AccountActionEmailListener(EmailSender emailSender) {
        this.emailSender = emailSender;
    }

    @TransactionalEventListener
    public void sendAfterCommit(AccountActionEmailRequested event) {
        if (!emailSender.isConfigured()) {
            log.warn("account action email not sent because smtp is not configured; purpose={}", event.purpose());
            return;
        }
        String action = event.purpose() == AccountActionPurpose.EMAIL_VERIFICATION
                ? "Verify your SmartKey owner account" : "Reset your SmartKey password";
        String body = "<p>Use the secure link below. It can be used once and expires soon.</p>"
                + "<p><a href=\"" + event.actionUrl() + "\">" + action + "</a></p>";
        try {
            emailSender.send(event.messageId(), event.recipient(), new EmailContent(action, body));
        } catch (MailDeliveryException exception) {
            log.warn("account action email delivery failed; purpose={}, category={}", event.purpose(),
                    exception.category());
        }
    }
}
