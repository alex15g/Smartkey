package com.smartkey.ical;

import java.time.Instant;

public record IcalEvent(String uid, Instant startAt, Instant endAt, String summary) {
}
