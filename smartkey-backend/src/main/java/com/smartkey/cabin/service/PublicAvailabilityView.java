package com.smartkey.cabin.service;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record PublicAvailabilityView(UUID cabinId, String timezone, LocalDate from, LocalDate to,
                                     List<UnavailablePeriod> unavailablePeriods) {
    public record UnavailablePeriod(LocalDate checkIn, LocalDate checkOut) { }
}
