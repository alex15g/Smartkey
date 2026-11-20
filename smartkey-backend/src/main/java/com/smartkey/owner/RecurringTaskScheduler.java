package com.smartkey.owner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

//repeated runs are safe, a due date creates at most one ticket per task
@Component
@ConditionalOnProperty(prefix = "smartkey.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RecurringTaskScheduler {

    private static final Logger log = LoggerFactory.getLogger(RecurringTaskScheduler.class);

    private final RecurringTaskService tasks;

    public RecurringTaskScheduler(RecurringTaskService tasks) {
        this.tasks = tasks;
    }

    @Scheduled(cron = "0 0 6 * * *")
    public void generateDueTickets() {
        int created = tasks.generateDueTickets();
        if (created > 0) {
            log.info("{} maintenance tickets were created from recurring tasks", created);
        }
    }
}
