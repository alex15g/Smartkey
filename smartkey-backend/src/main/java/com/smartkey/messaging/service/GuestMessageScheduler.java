package com.smartkey.messaging.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "smartkey.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class GuestMessageScheduler {

    private final GuestMessageDispatcher dispatcher;

    public GuestMessageScheduler(GuestMessageDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Scheduled(fixedDelayString = "PT5S", initialDelayString = "PT15S")
    public void dispatchDueMessages() {
        dispatcher.dispatchDue();
    }

    @Scheduled(cron = "0 0 3 * * *")
    public void clearExpiredGuestLinks() {
        dispatcher.clearExpiredLinks();
    }

}
