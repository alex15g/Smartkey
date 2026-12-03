package com.smartkey.access.service;

import java.time.Clock;

import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.smartkey.access.domain.AccessCodeRepository;
import com.smartkey.reservation.service.ReservationCancelledEvent;
import com.smartkey.reservation.service.ReservationNoShowEvent;
import com.smartkey.reservation.service.ReservationUpdatedEvent;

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
    @Order(0)
    public void onCancelled(ReservationCancelledEvent event) {
        codes.revokeActiveForReservation(event.reservationId(), clock.instant());
    }

    @EventListener
    @Order(0)
    public void onNoShow(ReservationNoShowEvent event) {
        codes.revokeActiveForReservation(event.reservationId(), clock.instant());
    }

    //only new dates or a new guest email make the issued pins wrong
    @EventListener
    @Order(0)
    public void onUpdated(ReservationUpdatedEvent event) {
        if (!event.accessChanged()) return;
        codes.revokeActiveForReservation(event.reservationId(), clock.instant());
    }
}
