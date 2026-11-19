package com.smartkey.messaging.service;

import java.time.Clock;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.messaging.config.MessagingProperties;
import com.smartkey.messaging.domain.GuestMessageRepository;

//one reminder per deposit and one per balance, the unique message revision prevents repeats
@Service
public class PaymentReminderService {

    private static final int BATCH_SIZE = 100;

    private final GuestMessageRepository messages;
    private final GuestMessageService messageService;
    private final MessagingProperties properties;
    private final Clock clock;

    public PaymentReminderService(GuestMessageRepository messages, GuestMessageService messageService,
                                  MessagingProperties properties, Clock clock) {
        this.messages = messages;
        this.messageService = messageService;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public void scheduleDue() {
        var dueBefore = clock.instant().plus(properties.getPaymentReminderLead());
        messages.findPaymentReminderCandidates(dueBefore, BATCH_SIZE).forEach(messageService::createPaymentReminder);
    }
}
