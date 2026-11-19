package com.smartkey.reservation.web;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.reservation.service.OwnerStayTimeRequestView;

public record StayTimeRequestResponse(UUID id, UUID reservationId, String kind, String status, Instant requestedAt,
                                      Instant originalAt, String guestNote, String decisionReason, Instant createdAt,
                                      Instant decidedAt, UUID cabinId, String cabinName, String guestName,
                                      Instant checkIn, Instant checkOut, Instant neighbourAt, boolean conflict) {

    public static StayTimeRequestResponse from(OwnerStayTimeRequestView view) {
        var r = view.request();
        return new StayTimeRequestResponse(r.id(), r.reservationId(), r.kind().name(), r.status().name(),
                r.requestedAt(), r.originalAt(), r.guestNote(), r.decisionReason(), r.createdAt(), r.decidedAt(),
                view.cabinId(), view.cabinName(), view.guestName(), view.checkIn(), view.checkOut(),
                view.neighbourAt(), view.conflict());
    }
}
