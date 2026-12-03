package com.smartkey.reservation.service;

import java.util.UUID;

//stayChanged is true when dates, guest count or total price changed
//accessChanged is true when the dates or the guest email changed: only then the pins and the guest link are replaced
//and the arrival messages are planned again, an edit of the name alone changes nothing for the guest
public record ReservationUpdatedEvent(UUID reservationId, int revision, boolean stayChanged, boolean accessChanged) {
}
