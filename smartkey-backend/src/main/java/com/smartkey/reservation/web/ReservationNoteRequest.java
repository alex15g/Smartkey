package com.smartkey.reservation.web;

import jakarta.validation.constraints.Size;

public record ReservationNoteRequest(@Size(max = 2000) String note) {
}
