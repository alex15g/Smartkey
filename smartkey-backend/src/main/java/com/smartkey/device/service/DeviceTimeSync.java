package com.smartkey.device.service;

import java.time.Clock;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartkey.device.protocol.Topics;
import com.smartkey.device.protocol.TimeSyncMessage;

//a box on a network without internet has no sntp, it takes the time from the backend instead
//the answer to every heartbeat is enough: the box sends one at connect and every 30 seconds
@Component
public class DeviceTimeSync {

    private static final Logger log = LoggerFactory.getLogger(DeviceTimeSync.class);

    private final CommandPublisher publisher;
    private final ObjectMapper mapper;
    private final Clock clock;

    public DeviceTimeSync(CommandPublisher publisher, ObjectMapper mapper, Clock clock) {
        this.publisher = publisher;
        this.mapper = mapper;
        this.clock = clock;
    }

    //after the commit, a failed send never undoes the heartbeat
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onHeartbeat(HeartbeatReceivedEvent event) {
        try {
            String payload = mapper.writeValueAsString(TimeSyncMessage.of(UUID.randomUUID(), clock.instant()));
            publisher.publishAtMostOnce(Topics.commands(event.deviceId()), payload);
        } catch (JsonProcessingException | RuntimeException ex) {
            //the next heartbeat sends it again
            log.debug("time not sent to {}: {}", event.deviceId(), ex.getClass().getSimpleName());
        }
    }
}
