package com.smartkey.access.service;

import java.time.Clock;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.smartkey.access.domain.AccessCodeRepository;
import com.smartkey.reservation.service.ReservationCancelledEvent;

//runs in the transaction of the cancellation, both succeed or both roll back
@Component
public class ReservationCancelledListener {

    private final AccessCodeRepository codes;
    private final Clock clock;

    public ReservationCancelledListener(AccessCodeRepository codes, Clock clock) {
        this.codes = codes;
        this.clock = clock;
    }

    @EventListener
    public void onCancelled(ReservationCancelledEvent event) {
        codes.revokeActiveForReservation(event.reservationId(), clock.instant());
    }
}
