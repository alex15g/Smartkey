package com.smartkey.ical;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "smartkey.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class IcalImportScheduler {

    private final IcalService service;

    public IcalImportScheduler(IcalService service) {
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${smartkey.ical.sync-delay:PT5M}")
    public void synchronizeDueFeeds() {
        service.claimDueFeeds(10).forEach(service::sync);
    }
}
