package com.smartkey.messaging.web;

import java.time.LocalTime;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record GuestCheckInBody(
        @NotNull LocalTime estimatedArrivalTime,
        @Pattern(regexp = "^[A-Za-z0-9 -]{0,16}$") String vehiclePlate,
        @AssertTrue boolean rulesAccepted) {
}
