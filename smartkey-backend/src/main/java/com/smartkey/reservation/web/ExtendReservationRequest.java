package com.smartkey.reservation.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record ExtendReservationRequest(@Min(1) @Max(90) int days) {
}
