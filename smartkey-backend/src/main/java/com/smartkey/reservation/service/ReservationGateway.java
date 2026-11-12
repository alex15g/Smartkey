package com.smartkey.reservation.service;

import java.time.Instant;
import java.util.UUID;

//what other modules are allowed to ask from the reservation module
public interface ReservationGateway {

    //throws not found when the reservation belongs to another owner
    ReservationView viewForOwner(UUID reservationId, UUID ownerId);

    //the key left the box: the confirmed stay that is running at that moment starts, false when there is none
    boolean markCheckedIn(UUID cabinId, Instant at);

    //the key is back: the latest running or overdue stay of the cabin ends, false when there is none
    boolean markCheckedOut(UUID cabinId);
}
