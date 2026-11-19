package com.smartkey.reservation.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StayTimeDecisionRequest(@NotBlank @Size(max = 500) String reason) {
}
