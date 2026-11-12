package com.smartkey.device.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

//the first listener of alerts, the messaging step adds email next to it
@Component
public class LoggingAlertListener {

    private static final Logger log = LoggerFactory.getLogger(LoggingAlertListener.class);

    @EventListener
    public void onAlert(DeviceAlertEvent alert) {
        log.warn("device alert {} on {}: {}", alert.type(), alert.deviceId(), alert.message());
    }
}
