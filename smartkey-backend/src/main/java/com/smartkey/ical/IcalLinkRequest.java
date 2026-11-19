package com.smartkey.ical;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

public record IcalLinkRequest(@NotNull UUID reservationId) {
}
