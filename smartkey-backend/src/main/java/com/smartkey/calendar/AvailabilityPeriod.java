package com.smartkey.calendar;

import java.time.Instant;

public record AvailabilityPeriod(Instant startAt, Instant endAt) { }
