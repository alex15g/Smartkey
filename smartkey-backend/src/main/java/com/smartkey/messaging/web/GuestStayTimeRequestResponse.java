package com.smartkey.messaging.web;

import java.time.Instant;

import com.smartkey.reservation.domain.StayTimeRequest;

//what the guest sees about a request, the owner reason is shown only after a decision
public record GuestStayTimeRequestResponse(String kind, String status, Instant requestedAt, String decisionReason) {

    public static GuestStayTimeRequestResponse from(StayTimeRequest request) {
        return new GuestStayTimeRequestResponse(request.kind().name(), request.status().name(),
                request.requestedAt(), request.decisionReason());
    }
}
