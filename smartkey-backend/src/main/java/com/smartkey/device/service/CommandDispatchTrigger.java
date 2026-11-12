package com.smartkey.device.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

//after the commit the command is visible, send it now so the guest does not wait for the poll
@Component
public class CommandDispatchTrigger {

    private static final Logger log = LoggerFactory.getLogger(CommandDispatchTrigger.class);

    private final CommandDispatcher dispatcher;

    public CommandDispatchTrigger(CommandDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCommandQueued(CommandQueuedEvent event) {
        try {
            dispatcher.dispatchPending();
        } catch (RuntimeException ex) {
            //the scheduled job picks it up later
            log.warn("immediate dispatch failed", ex);
        }
    }
}
