package com.smartkey.owner;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

//repeated runs are safe, the unique key of the notification keeps one alert per reservation
@Component
@ConditionalOnProperty(prefix = "smartkey.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OwnerNotificationScheduler {

    private static final Logger log = LoggerFactory.getLogger(OwnerNotificationScheduler.class);

    private final OwnerAccessWatchdog watchdog;
    private final Clock clock;

    public OwnerNotificationScheduler(OwnerAccessWatchdog watchdog, Clock clock) {
        this.watchdog = watchdog;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT1M")
    public void checkMissingAccessCodes() {
        int found = watchdog.notifyMissingAccessCodes(clock.instant());
        if (found > 0) {
            log.warn("{} confirmed stays are close to arrival without delivered access codes", found);
        }
    }
}
