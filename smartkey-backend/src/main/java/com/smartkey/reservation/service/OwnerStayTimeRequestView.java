package com.smartkey.reservation.service;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.reservation.domain.StayTimeRequest;

//neighbourAt is the next check-in (late check-out) or the previous check-out (early check-in) on the cabin
public record OwnerStayTimeRequestView(StayTimeRequest request, UUID cabinId, String cabinName, String guestName,
                                       Instant checkIn, Instant checkOut, Instant neighbourAt, boolean conflict) {
}
