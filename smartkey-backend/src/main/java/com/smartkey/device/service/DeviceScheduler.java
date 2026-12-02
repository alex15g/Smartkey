package com.smartkey.device.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

//only triggers, the work is in the services
@Component
@ConditionalOnProperty(prefix = "smartkey.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DeviceScheduler {

    private final CommandDispatcher dispatcher;
    private final DeviceWatchdog watchdog;
    private final DeviceCleanupService cleanup;
    private final OfflineDoorCheck offlineDoors;
    private final DoorLeftOpenWatchdog doorWatchdog;

    public DeviceScheduler(CommandDispatcher dispatcher, DeviceWatchdog watchdog, DeviceCleanupService cleanup,
                           OfflineDoorCheck offlineDoors, DoorLeftOpenWatchdog doorWatchdog) {
        this.dispatcher = dispatcher;
        this.watchdog = watchdog;
        this.cleanup = cleanup;
        this.offlineDoors = offlineDoors;
        this.doorWatchdog = doorWatchdog;
    }

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT30S")
    public void alertDoorsLeftOpen() {
        doorWatchdog.alertDoorsLeftOpen();
    }

    //an offline door opening still waiting for its code report is alerted after door-match-wait
    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT30S")
    public void alertOverdueOfflineDoors() {
        offlineDoors.alertOverdue();
    }

    //safety net for the commands that the immediate dispatch could not send
    @Scheduled(fixedDelayString = "PT1S", initialDelayString = "PT10S")
    public void dispatchPending() {
        dispatcher.dispatchPending();
    }

    @Scheduled(fixedDelayString = "PT1S", initialDelayString = "PT10S")
    public void requeueUnacked() {
        dispatcher.requeueUnacked();
    }

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT30S")
    public void checkHeartbeats() {
        watchdog.markSilentOffline();
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void cleanup() {
        cleanup.purge();
    }

    //separate from cleanup() so a failure here cannot roll back the other purges
    @Scheduled(cron = "0 45 3 * * *")
    public void cleanupDeadLetters() {
        cleanup.purgeDeadLetters();
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT1M")
    public void cleanupRateLimits() {
        cleanup.purgeExpiredRateLimits();
    }
}
