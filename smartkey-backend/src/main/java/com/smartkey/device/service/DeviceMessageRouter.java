package com.smartkey.device.service;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.smartkey.device.protocol.AckMessage;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.DeviceTopic;
import com.smartkey.device.protocol.EventMessage;
import com.smartkey.device.protocol.ScanMessage;
import com.smartkey.device.protocol.StatusMessage;
import com.smartkey.device.protocol.Topics;

//the single entry of every inbound message, it knows nothing about mqtt itself
@Component
public class DeviceMessageRouter {

    private static final Logger log = LoggerFactory.getLogger(DeviceMessageRouter.class);

    private final ScanService scans;
    private final CommandService commands;
    private final DeviceEventService events;
    private final DeviceStatusService statuses;
    private final ObjectMapper mapper;

    public DeviceMessageRouter(ScanService scans, CommandService commands, DeviceEventService events,
                               DeviceStatusService statuses, ObjectMapper mapper) {
        this.scans = scans;
        this.commands = commands;
        this.events = events;
        this.statuses = statuses;
        this.mapper = mapper;
    }

    //false when the message cannot be read, the caller keeps it as a dead letter
    public boolean route(String topic, String payload) {
        Optional<DeviceTopic> parsed = Topics.parse(topic);
        if (parsed.isEmpty()) {
            log.warn("message on an unknown topic {}", topic);
            return false;
        }
        DeviceTopic target = parsed.get();
        return dispatch(target, payload);
    }

    private boolean dispatch(DeviceTopic target, String payload) {
        String deviceId = target.deviceId();
        Object message;
        try {
            message = switch (target.channel()) {
                case SCAN -> mapper.readValue(payload, ScanMessage.class);
                case ACKS -> mapper.readValue(payload, AckMessage.class);
                case EVENTS -> mapper.readValue(payload, EventMessage.class);
                case STATUS -> mapper.readValue(payload, StatusMessage.class);
                case COMMANDS -> null;
            };
        } catch (JsonProcessingException ex) {
            log.warn("invalid {} message from {}", target.channel(), deviceId);
            return false;
        }
        //a json "null" payload parses without error but carries no message
        if (message == null && target.channel() != Channel.COMMANDS) {
            log.warn("empty {} message from {}", target.channel(), deviceId);
            return false;
        }
        switch (target.channel()) {
            case SCAN -> scans.handle(deviceId, (ScanMessage) message);
            case ACKS -> commands.onAck(deviceId, (AckMessage) message);
            case EVENTS -> events.handle(deviceId, (EventMessage) message);
            case STATUS -> statuses.handle(deviceId, (StatusMessage) message);
            case COMMANDS -> log.debug("own command message ignored");
        }
        return true;
    }
}
