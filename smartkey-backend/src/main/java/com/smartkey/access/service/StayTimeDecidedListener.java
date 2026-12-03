package com.smartkey.access.service;

import java.time.Instant;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.smartkey.access.config.AccessProperties;
import com.smartkey.access.domain.AccessCodeRepository;
import com.smartkey.access.domain.AccessWindows;
import com.smartkey.reservation.service.ReservationExtendedEvent;
import com.smartkey.reservation.service.ReservationProperties;
import com.smartkey.reservation.service.StayTimeDecidedEvent;

//runs in the transaction of the approval or the extension, the active code keeps its pins and gets the new windows
@Component
public class StayTimeDecidedListener {

    private final AccessCodeRepository codes;
    private final AccessProperties properties;
    private final ReservationProperties reservationProperties;

    public StayTimeDecidedListener(AccessCodeRepository codes, AccessProperties properties,
                                   ReservationProperties reservationProperties) {
        this.codes = codes;
        this.properties = properties;
        this.reservationProperties = reservationProperties;
    }

    @EventListener
    @Order(0)
    public void onDecided(StayTimeDecidedEvent event) {
        if (!event.approved()) {
            return;
        }
        moveWindows(event.reservationId(), event.checkIn(), event.checkOut());
    }

    @EventListener
    @Order(0)
    public void onExtended(ReservationExtendedEvent event) {
        moveWindows(event.reservationId(), event.checkIn(), event.checkOut());
    }

    private void moveWindows(UUID reservationId, Instant checkIn, Instant checkOut) {
        codes.findFirstByReservationIdAndRevokedAtIsNullOrderByCreatedAtDesc(reservationId)
                .ifPresent(code -> code.adjustWindows(AccessWindows.forStay(checkIn, checkOut,
                        properties.departureLead(), reservationProperties.departureGrace())));
    }
}
