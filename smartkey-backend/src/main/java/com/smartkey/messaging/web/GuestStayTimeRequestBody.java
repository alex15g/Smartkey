package com.smartkey.messaging.web;

import java.time.LocalTime;

import com.smartkey.reservation.domain.StayTimeKind;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

//time is a local time of the property on the day of the standard check-in or check-out
public record GuestStayTimeRequestBody(@NotNull StayTimeKind kind, @NotNull LocalTime time,
                                       @Size(max = 500) String note) {
}
