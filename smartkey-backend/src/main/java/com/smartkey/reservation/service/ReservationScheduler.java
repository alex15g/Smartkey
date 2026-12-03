package com.smartkey.reservation.service;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

//stays that passed the check-out time and still hold the key become overdue
//confirmed stays that passed it without a check-in become no-show
@Component
@ConditionalOnProperty(prefix = "smartkey.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ReservationScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReservationScheduler.class);

    private final ReservationService reservations;
    private final ReservationProperties properties;
    private final Clock clock;

    public ReservationScheduler(ReservationService reservations, ReservationProperties properties, Clock clock) {
        this.reservations = reservations;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT30S")
    public void markOverdue() {
        int marked = reservations.markOverdue(clock.instant().minus(properties.departureGrace()));
        if (marked > 0) {
            log.warn("{} stays are overdue, the key was not returned", marked);
        }
    }

    //confirmed stays whose window is over and that never had a check-in are closed as no-show
    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT45S")
    public void markNoShow() {
        int marked = reservations.markNoShow(clock.instant().minus(properties.departureGrace()));
        if (marked > 0) {
            log.info("{} confirmed stays closed as no-show", marked);
        }
    }
}
