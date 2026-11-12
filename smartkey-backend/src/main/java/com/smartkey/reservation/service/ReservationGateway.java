package com.smartkey.reservation.service;

import java.util.UUID;

//what other modules are allowed to ask from the reservation module
public interface ReservationGateway {

    //throws not found when the reservation belongs to another owner
    ReservationView viewForOwner(UUID reservationId, UUID ownerId);
}
