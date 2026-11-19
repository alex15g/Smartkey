package com.smartkey.privacy;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

//once a day finished reservations past the retention period lose their guest data
//the timer only runs when scheduling is enabled, tests call run() by hand
@Component
public class GuestAnonymizationScheduler {

    private static final Logger log = LoggerFactory.getLogger(GuestAnonymizationScheduler.class);
    private static final int BATCH_SIZE = 100;

    private final GuestAnonymizationService service;

    public GuestAnonymizationScheduler(GuestAnonymizationService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void anonymizeExpired() {
        run();
    }

    //returns how many reservations were anonymized
    public int run() {
        int total = 0;
        int failed;
        List<UUID> batch;
        do {
            batch = service.findDue(BATCH_SIZE);
            failed = 0;
            for (UUID id : batch) {
                try {
                    if (service.anonymizeRetained(id)) {
                        total++;
                    }
                } catch (RuntimeException ex) {
                    failed++;
                    log.error("guest data of reservation {} could not be anonymized", id, ex);
                }
            }
            //a failing row would come back in the next batch, so stop and retry the next day
        } while (batch.size() == BATCH_SIZE && failed == 0);
        if (total > 0) {
            log.info("{} reservations were anonymized after the retention period", total);
        }
        return total;
    }
}
