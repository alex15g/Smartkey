package com.smartkey.access.service;

import java.time.Clock;

import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.smartkey.access.domain.AccessCodeRepository;
import com.smartkey.reservation.service.ReservationCheckedInEvent;

//runs in the transaction of the check-in: the arrival pin is used up together with the status change
@Component
public class ReservationCheckedInListener {

    private final AccessCodeRepository codes;
    private final Clock clock;

    public ReservationCheckedInListener(AccessCodeRepository codes, Clock clock) {
        this.codes = codes;
        this.clock = clock;
    }

    @EventListener
    @Order(0)
    public void onCheckedIn(ReservationCheckedInEvent event) {
        codes.findFirstByReservationIdAndRevokedAtIsNullOrderByCreatedAtDesc(event.reservationId())
                .ifPresent(code -> code.useArrivalOnCheckIn(clock.instant()));
    }
}
