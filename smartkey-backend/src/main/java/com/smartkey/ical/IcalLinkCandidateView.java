package com.smartkey.ical;

import java.time.Instant;
import java.util.UUID;

public record IcalLinkCandidateView(UUID reservationId, String guestName, Instant checkIn, Instant checkOut,
                                    String status, String source, boolean exactMatch) {
}
