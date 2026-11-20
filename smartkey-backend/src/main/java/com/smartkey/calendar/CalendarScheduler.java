package com.smartkey.calendar;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

//only triggers, the work is in the service
@Component
@ConditionalOnProperty(prefix = "smartkey.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class CalendarScheduler {

    private static final Logger log = LoggerFactory.getLogger(CalendarScheduler.class);

    private final ReservationHoldService holds;

    public CalendarScheduler(ReservationHoldService holds) {
        this.holds = holds;
    }

    @Scheduled(cron = "0 15 3 * * *")
    public void purgeExpiredHolds() {
        int removed = holds.purgeExpired();
        log.info("cleanup removed {} expired calendar holds", removed);
    }
}
